package com.royalepilot

import android.content.Context
import android.graphics.Bitmap
import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.io.ByteArrayInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipInputStream
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * On-device Clash Royale hand-card recognizer.
 *
 * Uses the published card_embedder ONNX model and its matching 128-D art
 * embeddings. Card crop coordinates follow the upstream 368x652 reference
 * layout and must still be checked against the actual device screenshot.
 */
object CardEmbeddingAnalyzer {
    private const val INPUT_WIDTH = 56
    private const val INPUT_HEIGHT = 72
    private const val SLOT_COUNT = 4
    private const val EMBEDDING_SIZE = 128
    private const val MIN_SIMILARITY = 0.55f
    private const val MIN_MARGIN = 0.14f

    data class Prediction(
        val slot: Int,
        val name: String?,
        val candidate: String?,
        val similarity: Float,
        val margin: Float,
        val confirmed: Boolean
    )

    internal data class Reference(val name: String, val vector: FloatArray)
    private data class NpyArray(
        val descriptor: String,
        val shape: IntArray,
        val dataOffset: Int,
        val bytes: ByteArray
    )

    @Volatile private var session: OrtSession? = null
    @Volatile private var environment: OrtEnvironment? = null
    @Volatile private var references: List<Reference> = emptyList()

    val isReady: Boolean
        get() = session != null && references.isNotEmpty()

    @Synchronized
    fun initialize(context: Context) {
        if (isReady) return
        val app = context.applicationContext
        val modelFile = ModelAssetInstaller.ensure(
            app,
            "models/card_embedder.onnx",
            "royale_card_embedder.onnx",
            "54e92ad95c049ac807c8739e0d794aa370b4f34ec713188ee17e185c6b8bb9e4",
            100_000L
        )
        val referenceFile = ModelAssetInstaller.ensure(
            app,
            "models/card_embeddings.npz",
            "royale_card_embeddings.npz",
            "76e024955f247d96bc788cbe7541b898715b6e55d631e48f4f70d7b887088cfc",
            1_000L
        )
        val loadedReferences = readReferences(referenceFile.inputStream())
        require(loadedReferences.isNotEmpty()) { "Card reference embeddings are empty" }

        val env = OrtEnvironment.getEnvironment()
        val options = OrtSession.SessionOptions()
        options.setIntraOpNumThreads(2)
        val loadedSession = try {
            env.createSession(modelFile.absolutePath, options)
        } finally {
            options.close()
        }
        try {
            // Validate the real ONNX input/output contract during initialization,
            // not on the first live game frame.
            val warmup = ByteBuffer.allocateDirect(SLOT_COUNT * INPUT_HEIGHT * INPUT_WIDTH * 3)
                .order(ByteOrder.nativeOrder())
            val tensor = OnnxTensor.createTensor(
                env, warmup,
                longArrayOf(SLOT_COUNT.toLong(), INPUT_HEIGHT.toLong(), INPUT_WIDTH.toLong(), 3L),
                OnnxJavaType.UINT8
            )
            try {
                loadedSession.run(mapOf(loadedSession.inputNames.first() to tensor)).use { result ->
                    @Suppress("UNCHECKED_CAST")
                    val output = result.get(loadedSession.outputNames.first()).get().getValue()
                        as? Array<FloatArray>
                    require(output != null && output.size == SLOT_COUNT &&
                        output.all { it.size == EMBEDDING_SIZE }) {
                        "Card model output shape is incompatible"
                    }
                }
            } finally {
                tensor.close()
            }
        } catch (error: Exception) {
            loadedSession.close()
            throw IllegalStateException("Card model warmup failed: ${error.javaClass.simpleName}", error)
        }
        environment = env
        references = loadedReferences
        session = loadedSession
    }

    @Synchronized
    fun recognize(bitmap: Bitmap): List<Prediction> {
        val activeSession = session ?: return emptyList()
        val env = environment ?: return emptyList()
        if (bitmap.width < 100 || bitmap.height < 200) return emptyList()

        val input = makeInput(bitmap)
        val inputName = activeSession.inputNames.first()
        val outputName = activeSession.outputNames.first()
        val tensor = OnnxTensor.createTensor(
            env,
            input,
            longArrayOf(SLOT_COUNT.toLong(), INPUT_HEIGHT.toLong(), INPUT_WIDTH.toLong(), 3L),
            OnnxJavaType.UINT8
        )
        val embeddings = try {
            activeSession.run(mapOf(inputName to tensor)).use { result ->
                @Suppress("UNCHECKED_CAST")
                (result.get(outputName).get().getValue() as Array<FloatArray>)
            }
        } finally {
            tensor.close()
        }
        if (embeddings.size != SLOT_COUNT || embeddings.any { it.size != EMBEDDING_SIZE }) {
            return emptyList()
        }

        val predictions = embeddings.mapIndexed { index, vector ->
            val normalized = normalize(vector)
            if (normalized.all { it == 0f } || normalized.any { !it.isFinite() }) {
                return@mapIndexed Prediction(index, null, null, -1f, 0f, false)
            }
            val ranked = references.map { ref -> ref to cosine(normalized, ref.vector) }
                .sortedByDescending { it.second }
            val best = ranked.first()
            val second = ranked.getOrNull(1)?.second ?: -1f
            val margin = best.second - second
            val isBlank = best.first.name.equals("blank", ignoreCase = true)
            // Blank is a classification too: never mark a slot empty solely
            // because "blank" happened to rank first among weak matches.
            val confirmed = isConfidentMatch(best.second, margin)
            Prediction(
                slot = index,
                name = if (confirmed && !isBlank) displayName(best.first.name) else null,
                candidate = if (isBlank) null else displayName(best.first.name),
                similarity = best.second,
                margin = margin,
                confirmed = confirmed
            )
        }

        // Two hand slots cannot contain the same deck card. If the unrestricted
        // catalogue produces duplicate winners, withhold both labels instead
        // of silently forcing a potentially incorrect assignment.
        val duplicates = predictions.filter { it.candidate != null }
            .groupBy { baseCardName(it.candidate!!) }
            .filterValues { it.size > 1 }
            .keys
        return predictions.map { prediction ->
            if (prediction.candidate != null && baseCardName(prediction.candidate) in duplicates) {
                prediction.copy(name = null, confirmed = false)
            } else prediction
        }
    }

    internal fun isConfidentMatch(similarity: Float, margin: Float): Boolean =
        similarity.isFinite() && margin.isFinite() &&
            similarity >= MIN_SIMILARITY && margin >= MIN_MARGIN

    internal fun cosine(a: FloatArray, b: FloatArray): Float {
        if (a.size != b.size || a.isEmpty()) return -1f
        var dot = 0f
        var normA = 0f
        var normB = 0f
        for (i in a.indices) {
            val av = a[i]
            val bv = b[i]
            if (!av.isFinite() || !bv.isFinite()) return -1f
            dot += av * bv
            normA += av * av
            normB += bv * bv
        }
        if (!dot.isFinite() || !normA.isFinite() || !normB.isFinite() ||
            normA <= 1e-12f || normB <= 1e-12f) return -1f
        val similarity = dot / (sqrt(normA) * sqrt(normB))
        return if (similarity.isFinite()) similarity.coerceIn(-1f, 1f) else -1f
    }

    private fun makeInput(bitmap: Bitmap): ByteBuffer {
        val buffer = ByteBuffer.allocateDirect(SLOT_COUNT * INPUT_HEIGHT * INPUT_WIDTH * 3)
            .order(ByteOrder.nativeOrder())
        for (slot in 0 until SLOT_COUNT) {
            val tallHud = bitmap.width.toFloat() / bitmap.height.toFloat() in 0.44f..0.46f
            val left = if (tallHud) 0.224f + slot * 0.190f else (87f + slot * 66f) / 368f
            val right = if (tallHud) left + 0.176f else (87f + slot * 66f + 61f) / 368f
            val top = if (tallHud) 0.864f else 546f / 652f
            val bottom = if (tallHud) 0.965f else 622f / 652f
            val x0 = (bitmap.width * left).roundToInt().coerceIn(0, bitmap.width - 1)
            val y0 = (bitmap.height * top).roundToInt().coerceIn(0, bitmap.height - 1)
            val x1 = (bitmap.width * right).roundToInt().coerceIn(x0 + 1, bitmap.width)
            val y1 = (bitmap.height * bottom).roundToInt().coerceIn(y0 + 1, bitmap.height)
            val crop = Bitmap.createBitmap(bitmap, x0, y0, x1 - x0, y1 - y0)
            val scaled = Bitmap.createScaledBitmap(crop, INPUT_WIDTH, INPUT_HEIGHT, true)
            if (scaled !== crop) crop.recycle()
            try {
                val pixels = IntArray(INPUT_WIDTH * INPUT_HEIGHT)
                scaled.getPixels(pixels, 0, INPUT_WIDTH, 0, 0, INPUT_WIDTH, INPUT_HEIGHT)
                for (pixel in pixels) {
                    buffer.put(((pixel shr 16) and 255).toByte())
                    buffer.put(((pixel shr 8) and 255).toByte())
                    buffer.put((pixel and 255).toByte())
                }
            } finally {
                scaled.recycle()
            }
        }
        buffer.rewind()
        return buffer
    }

    private fun normalize(values: FloatArray): FloatArray {
        if (values.isEmpty() || values.any { !it.isFinite() }) return FloatArray(values.size)
        var normSquared = 0f
        for (value in values) normSquared += value * value
        val norm = sqrt(normSquared)
        return if (!norm.isFinite() || norm <= 1e-8f) {
            FloatArray(values.size)
        } else {
            FloatArray(values.size) { values[it] / norm }
        }
    }

    private fun displayName(raw: String): String =
        if (raw.endsWith("_ev1")) raw.removeSuffix("_ev1") + " • эволюция" else raw

    private fun baseCardName(display: String): String =
        display.removeSuffix(" • эволюция")

    private fun readReferences(input: java.io.InputStream): List<Reference> {
        var namesArray: NpyArray? = null
        var vectorsArray: NpyArray? = null
        ZipInputStream(input).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                when (entry.name.substringAfterLast('/')) {
                    "names.npy" -> namesArray = parseNpy(zip.readBytes())
                    "vectors.npy" -> vectorsArray = parseNpy(zip.readBytes())
                }
                zip.closeEntry()
            }
        }
        val names = decodeNames(requireNotNull(namesArray) { "names.npy missing from card embeddings" })
        val vectors = requireNotNull(vectorsArray) { "vectors.npy missing from card embeddings" }
        require(vectors.shape.size == 2 && vectors.shape[1] == EMBEDDING_SIZE)
        require(vectors.shape[0] == names.size)
        require(vectors.descriptor.endsWith("f4")) { "Expected float32 card vectors" }
        val data = ByteBuffer.wrap(vectors.bytes).order(ByteOrder.LITTLE_ENDIAN)
        val offset = vectors.dataOffset
        return names.mapIndexedNotNull { row, name ->
            val vector = FloatArray(EMBEDDING_SIZE) { column ->
                data.getFloat(offset + (row * EMBEDDING_SIZE + column) * 4)
            }
            val normalized = normalize(vector)
            if (normalized.all { it == 0f }) null else Reference(name, normalized)
        }
    }

    private fun decodeNames(array: NpyArray): List<String> {
        require(array.shape.size == 1) { "Expected one-dimensional card names" }
        val count = array.shape[0]
        val data = ByteBuffer.wrap(array.bytes).order(ByteOrder.LITTLE_ENDIAN)
        val offset = array.dataOffset
        return when {
            array.descriptor.startsWith("<U") -> {
                val chars = array.descriptor.removePrefix("<U").toInt()
                val itemBytes = chars * 4
                List(count) { index ->
                    val text = StringBuilder()
                    for (character in 0 until chars) {
                        val codePoint = data.getInt(offset + index * itemBytes + character * 4)
                        if (codePoint == 0) break
                        text.appendCodePoint(codePoint)
                    }
                    text.toString()
                }
            }
            array.descriptor.startsWith("|S") -> {
                val itemBytes = array.descriptor.removePrefix("|S").toInt()
                List(count) { index ->
                    val start = offset + index * itemBytes
                    var end = start
                    while (end < start + itemBytes && array.bytes[end].toInt() != 0) end++
                    String(array.bytes, start, end - start, Charsets.UTF_8)
                }
            }
            else -> error("Unsupported card-name array type: " + array.descriptor)
        }
    }

    private fun parseNpy(bytes: ByteArray): NpyArray {
        require(bytes.size >= 10 && bytes[0] == 0x93.toByte() &&
            String(bytes, 1, 5, Charsets.US_ASCII) == "NUMPY") { "Invalid NPY array" }
        val version = bytes[6].toInt() and 255
        val headerOffset: Int
        val headerLength: Int
        if (version == 1) {
            headerOffset = 10
            headerLength = (bytes[8].toInt() and 255) or ((bytes[9].toInt() and 255) shl 8)
        } else {
            require(bytes.size >= 12)
            headerOffset = 12
            headerLength = ByteBuffer.wrap(bytes, 8, 4).order(ByteOrder.LITTLE_ENDIAN).int
        }
        val header = String(bytes, headerOffset, headerLength, Charsets.US_ASCII)
        val descriptor = Regex("""['"]descr['"]\s*:\s*['"]([^'"]+)['"]""")
            .find(header)?.groupValues?.get(1) ?: error("NPY dtype missing")
        val shapeText = Regex("""['"]shape['"]\s*:\s*\(([^)]*)\)""")
            .find(header)?.groupValues?.get(1) ?: error("NPY shape missing")
        val shape = shapeText.split(',').mapNotNull { it.trim().toIntOrNull() }.toIntArray()
        val dataOffset = headerOffset + headerLength
        require(dataOffset <= bytes.size)
        return NpyArray(descriptor, shape, dataOffset, bytes)
    }
}
