package com.royalepilot

import android.content.Context
import android.graphics.BitmapFactory
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Downloads official Clash Royale card icon assets into the app cache and
 * builds local visual templates. The upstream list is third-party maintained
 * and may not include every current card.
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
                    if (!file.exists() || file.length() == 0L) {
                        if (!download(url, file)) {
                            failed++
                            continue
                        }
                    }
                    val bitmap = BitmapFactory.decodeFile(file.absolutePath)
                    if (bitmap == null) {
                        file.delete()
                        failed++
                        continue
                    }
                    try {
                        val fingerprint = CardVisualFingerprint.create(bitmap, 0f, 0f, 1f, 1f)
                        loaded.add(CardVisualFingerprint.Template(name, fingerprint))
                    } finally {
                        bitmap.recycle()
                    }
                }
                templates = loaded
                status = "Шаблонов карт: ${loaded.size}/${cards.length()} • ошибок загрузки: $failed"
            } catch (e: Exception) {
                status = "Не удалось загрузить базу карт: ${e.javaClass.simpleName}"
                started.set(false)
            }
        }, "RoyalePilot-CardTemplates").start()
    }

    private fun download(address: String, destination: File): Boolean {
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(address).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 12000
                requestMethod = "GET"
                setRequestProperty("User-Agent", "RoyalePilot/0.7")
            }
            if (connection.responseCode != HttpURLConnection.HTTP_OK) return false
            val temp = File(destination.parentFile, destination.name + ".part")
            connection.inputStream.use { input -> temp.outputStream().use { output -> input.copyTo(output) } }
            if (temp.length() < 1000L) {
                temp.delete()
                false
            } else {
                if (destination.exists()) destination.delete()
                temp.renameTo(destination)
            }
        } catch (_: Exception) {
            false
        } finally {
            connection?.disconnect()
        }
    }
}
