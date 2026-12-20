package com.royalepilot

import android.content.Context
import android.graphics.BitmapFactory
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Callable
import java.util.concurrent.CompletionService
import java.util.concurrent.ExecutorCompletionService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Loads the card catalogue into a small local visual-template cache.
 * Downloads are bounded and parallel; failed/corrupt entries are retried on
 * the next capture start. Matching remains conservative and is not gameplay-safe.
 */
object CardTemplateRepository {
    private const val MAX_IMAGE_BYTES = 8L * 1024L * 1024L
    private const val MAX_IMAGE_DIMENSION = 2048
    private const val WORKERS = 4

    private val started = AtomicBoolean(false)
    @Volatile private var templates: List<CardVisualFingerprint.Template> = emptyList()
    @Volatile var status: String = "База карт ещё не загружена"
        private set

    fun templates(): List<CardVisualFingerprint.Template> = templates

    fun start(context: Context) {
        if (!started.compareAndSet(false, true)) return
        val app = context.applicationContext
        Thread({
            val pool = Executors.newFixedThreadPool(WORKERS)
            try {
                val json = app.assets.open("card_catalog.json").bufferedReader().use { it.readText() }
                val cards = JSONObject(json).getJSONArray("cards")
                val cache = File(app.cacheDir, "card_templates").apply { mkdirs() }
                val completion: CompletionService<CardLoadResult> = ExecutorCompletionService(pool)

                for (i in 0 until cards.length()) {
                    val item = cards.getJSONObject(i)
                    val name = item.getString("name")
                    val address = item.getString("url")
                    val id = item.getInt("id")
                    completion.submit(Callable { loadCard(name, address, id, cache) })
                }

                val loaded = ArrayList<CardVisualFingerprint.Template>()
                var failed = 0
                for (done in 1..cards.length()) {
                    val result = completion.take().get()
                    result.template?.let { loaded.add(it) }
                    if (!result.success) failed++
                    status = "Загрузка базы карт: $done/${cards.length()} • готово: ${loaded.size} • ошибок: $failed"
                }

                templates = loaded
                status = "Шаблонов карт: ${loaded.size}/${cards.length()} • ошибок загрузки: $failed" +
                    if (failed > 0) " • повтор при следующем запуске захвата" else ""
                if (failed > 0) started.set(false)
            } catch (e: Exception) {
                status = "Не удалось загрузить базу карт: ${e.javaClass.simpleName} • повтор при следующем запуске"
                started.set(false)
            } finally {
                pool.shutdownNow()
            }
        }, "RoyalePilot-CardTemplates").start()
    }

    private data class CardLoadResult(
        val template: CardVisualFingerprint.Template?,
        val success: Boolean
    )

    private fun loadCard(name: String, address: String, id: Int, cache: File): CardLoadResult {
        val file = File(cache, "$id.png")
        var bitmap = if (file.isFile && file.length() in 1L..MAX_IMAGE_BYTES) {
            BitmapFactory.decodeFile(file.absolutePath)
        } else null

        if (bitmap == null) {
            file.delete()
            if (!download(address, file)) return CardLoadResult(null, false)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            if (bounds.outWidth !in 32..MAX_IMAGE_DIMENSION ||
                bounds.outHeight !in 32..MAX_IMAGE_DIMENSION) {
                file.delete()
                return CardLoadResult(null, false)
            }
            bitmap = BitmapFactory.decodeFile(file.absolutePath)
        }

        if (bitmap == null) {
            file.delete()
            return CardLoadResult(null, false)
        }

        return try {
            if (bitmap.width !in 32..MAX_IMAGE_DIMENSION ||
                bitmap.height !in 32..MAX_IMAGE_DIMENSION) {
                file.delete()
                CardLoadResult(null, false)
            } else {
                val fingerprint = CardVisualFingerprint.create(bitmap, 0f, 0f, 1f, 1f)
                CardLoadResult(CardVisualFingerprint.Template(name, fingerprint), true)
            }
        } catch (_: Exception) {
            file.delete()
            CardLoadResult(null, false)
        } finally {
            bitmap.recycle()
        }
    }

    private fun download(address: String, destination: File): Boolean {
        if (!address.startsWith("https://", ignoreCase = true)) return false
        var connection: HttpURLConnection? = null
        val temp = File(destination.parentFile, destination.name + ".part")
        return try {
            connection = (URL(address).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 12000
                requestMethod = "GET"
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "RoyalePilot/0.9")
            }
            if (connection.responseCode != HttpURLConnection.HTTP_OK) return false
            val declaredLength = connection.contentLengthLong
            if (declaredLength > MAX_IMAGE_BYTES) return false
            connection.inputStream.use { input ->
                temp.outputStream().use { output ->
                    val buffer = ByteArray(8192)
                    var total = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        if (total > MAX_IMAGE_BYTES) return false
                        output.write(buffer, 0, count)
                    }
                }
            }
            if (temp.length() < 1000L) {
                false
            } else {
                if (destination.exists()) destination.delete()
                temp.renameTo(destination)
            }
        } catch (_: Exception) {
            false
        } finally {
            temp.delete()
            connection?.disconnect()
        }
    }
}
