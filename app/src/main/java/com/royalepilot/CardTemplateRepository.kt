package com.royalepilot

import android.content.Context
import android.graphics.BitmapFactory
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Downloads card reference images into the app cache and builds local visual templates.
 * Failed entries are retried the next time screen capture starts.
 */
object CardTemplateRepository {
    private val started = AtomicBoolean(false)
    @Volatile private var templates: List<CardVisualFingerprint.Template> = emptyList()
    @Volatile var status: String = "База карт ещё не загружена"
        private set

    fun templates(): List<CardVisualFingerprint.Template> = templates

    fun start(context: Context) {
        if (!started.compareAndSet(false, true)) return
        val app = context.applicationContext
        Thread({
            try {
                val json = app.assets.open("card_catalog.json").bufferedReader().use { it.readText() }
                val cards = JSONObject(json).getJSONArray("cards")
                val cache = File(app.cacheDir, "card_templates").apply { mkdirs() }
                val loaded = ArrayList<CardVisualFingerprint.Template>()
                var failed = 0

                for (i in 0 until cards.length()) {
                    val item = cards.getJSONObject(i)
                    val name = item.getString("name")
                    val url = item.getString("url")
                    val id = item.getInt("id")
                    val file = File(cache, "$id.png")

                    var bitmap = if (file.isFile && file.length() >= 1000L) {
                        BitmapFactory.decodeFile(file.absolutePath)
                    } else null

                    if (bitmap == null) {
                        file.delete()
                        if (download(url, file)) {
                            bitmap = BitmapFactory.decodeFile(file.absolutePath)
                        }
                    }

                    if (bitmap == null) {
                        file.delete()
                        failed++
                    } else {
                        try {
                            if (bitmap.width < 32 || bitmap.height < 32) {
                                failed++
                            } else {
                                val fingerprint = CardVisualFingerprint.create(bitmap, 0f, 0f, 1f, 1f)
                                loaded.add(CardVisualFingerprint.Template(name, fingerprint))
                            }
                        } finally {
                            bitmap.recycle()
                        }
                    }

                    if ((i + 1) % 10 == 0 || i == cards.length() - 1) {
                        status = "Загрузка базы карт: ${i + 1}/${cards.length()} • готово: ${loaded.size} • ошибок: $failed"
                    }
                }

                templates = loaded
                status = "Шаблонов карт: ${loaded.size}/${cards.length()} • ошибок загрузки: $failed" +
                    if (failed > 0) " • повтор при следующем запуске захвата" else ""
                // Permit a retry after partial failures. Valid cached images are reused.
                if (failed > 0) started.set(false)
            } catch (e: Exception) {
                status = "Не удалось загрузить базу карт: ${e.javaClass.simpleName} • повтор при следующем запуске"
                started.set(false)
            }
        }, "RoyalePilot-CardTemplates").start()
    }

    private fun download(address: String, destination: File): Boolean {
        var connection: HttpURLConnection? = null
        val temp = File(destination.parentFile, destination.name + ".part")
        return try {
            connection = (URL(address).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 12000
                requestMethod = "GET"
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "RoyalePilot/0.8")
            }
            if (connection.responseCode != HttpURLConnection.HTTP_OK) return false
            connection.inputStream.use { input -> temp.outputStream().use { output -> input.copyTo(output) } }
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
