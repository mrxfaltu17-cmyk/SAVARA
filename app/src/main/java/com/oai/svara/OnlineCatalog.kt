package com.oai.svara

import android.content.Context
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/** Settings kept on the device (currently only the optional Jamendo client id). */
object Settings {
    private fun prefs(c: Context) = c.getSharedPreferences("svara_settings", Context.MODE_PRIVATE)
    fun jamendoKey(c: Context): String = prefs(c).getString("jamendo_key", "") ?: ""
    fun setJamendoKey(c: Context, key: String) = prefs(c).edit().putString("jamendo_key", key.trim()).apply()
}

internal fun httpGet(url: String): String {
    val connection = (URL(url).openConnection() as HttpURLConnection).apply {
        requestMethod = "GET"
        connectTimeout = 15_000
        readTimeout = 25_000
        instanceFollowRedirects = true
        setRequestProperty("User-Agent", "SvaraMusic/2.0 (Android music player)")
        setRequestProperty("Accept", "application/json")
    }
    try {
        val code = connection.responseCode
        val stream = if (code in 200..299) connection.inputStream else connection.errorStream
        val body = BufferedReader(InputStreamReader(stream, StandardCharsets.UTF_8)).use { it.readText() }
        if (code !in 200..299) error("HTTP $code")
        return body
    } finally {
        connection.disconnect()
    }
}

private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")

/** Audius: independent artists who publish for streaming. No account or key needed. */
object AudiusCatalog {
    private const val APP = "SvaraMusic"
    private const val BASE = "https://api.audius.co/v1"

    fun trending(): List<MusicTrack> = parse(httpGet("$BASE/tracks/trending?limit=30&app_name=$APP"))

    fun search(query: String): List<MusicTrack> =
        parse(httpGet("$BASE/tracks/search?query=${enc(query)}&limit=30&app_name=$APP"))

    private fun parse(json: String): List<MusicTrack> {
        val data = JSONObject(json).optJSONArray("data") ?: return emptyList()
        return buildList {
            for (i in 0 until data.length()) {
                val t = data.optJSONObject(i) ?: continue
                val id = t.optString("id")
                if (id.isBlank() || t.optBoolean("is_streamable", true).not()) continue
                val art = t.optJSONObject("artwork")
                add(MusicTrack(
                    id = "au:$id",
                    title = t.optString("title", "Untitled"),
                    artist = t.optJSONObject("user")?.optString("name").orEmpty(),
                    album = t.optString("genre"),
                    durationMs = t.optLong("duration") * 1000L,
                    uri = "$BASE/tracks/$id/stream?app_name=$APP",
                    source = "audius",
                    artworkUrl = art?.optString("150x150").orEmpty()
                ))
            }
        }
    }
}

/** Jamendo: Creative Commons music with real download links. Needs a free client id. */
object JamendoCatalog {
    private const val BASE = "https://api.jamendo.com/v3.0/tracks/"

    fun popular(key: String): List<MusicTrack> = fetch(key, "order=popularity_week")

    fun search(key: String, query: String): List<MusicTrack> =
        fetch(key, "order=relevance&search=${enc(query)}")

    private fun fetch(key: String, extra: String): List<MusicTrack> {
        val url = "$BASE?client_id=${enc(key)}&format=json&limit=30&imagesize=200&audioformat=mp32&$extra"
        val root = JSONObject(httpGet(url))
        val header = root.optJSONObject("headers")
        if (header != null && header.optString("status") == "failed") {
            error(header.optString("error_message", "Jamendo rejected the request"))
        }
        val results = root.optJSONArray("results") ?: return emptyList()
        return buildList {
            for (i in 0 until results.length()) {
                val t = results.optJSONObject(i) ?: continue
                val audio = t.optString("audio")
                if (audio.isBlank()) continue
                val dl = if (t.optBoolean("audiodownload_allowed", false)) t.optString("audiodownload") else ""
                add(MusicTrack(
                    id = "jm:${t.optString("id")}",
                    title = t.optString("name", "Untitled"),
                    artist = t.optString("artist_name"),
                    album = t.optString("album_name"),
                    durationMs = t.optLong("duration") * 1000L,
                    uri = audio,
                    source = "jamendo",
                    licenseUrl = t.optString("license_ccurl"),
                    artworkUrl = t.optString("image"),
                    downloadUrl = dl
                ))
            }
        }
    }
}
