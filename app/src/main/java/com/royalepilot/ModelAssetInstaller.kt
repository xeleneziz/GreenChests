package com.royalepilot

import android.content.Context
import java.io.File
import java.security.MessageDigest

/**
 * Installs model assets into the app cache and verifies their exact content.
 * This prevents stale/corrupt cached ONNX files surviving an app update.
 */
internal object ModelAssetInstaller {
    fun ensure(
        context: Context,
        assetPath: String,
        cacheFileName: String,
        expectedSha256: String,
        minimumBytes: Long
    ): File {
        require(expectedSha256.matches(Regex("[0-9a-f]{64}")))
        val target = File(context.cacheDir, cacheFileName)
        if (target.isFile && target.length() >= minimumBytes &&
            sha256(target) == expectedSha256) return target

        val temporary = File(context.cacheDir, "$cacheFileName.download")
        try {
            context.assets.open(assetPath).use { input ->
                temporary.outputStream().buffered().use { output -> input.copyTo(output) }
            }
            require(temporary.isFile && temporary.length() >= minimumBytes) {
                "Model asset is incomplete: $assetPath"
            }
            require(sha256(temporary) == expectedSha256) {
                "Model asset checksum mismatch: $assetPath"
            }
            if (target.exists() && !target.delete()) {
                error("Cannot replace cached model: $cacheFileName")
            }
            if (!temporary.renameTo(target)) {
                temporary.copyTo(target, overwrite = true)
                temporary.delete()
            }
            require(target.isFile && sha256(target) == expectedSha256) {
                "Installed model checksum mismatch: $cacheFileName"
            }
            return target
        } finally {
            if (temporary.exists()) temporary.delete()
        }
    }

    internal fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(16 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
