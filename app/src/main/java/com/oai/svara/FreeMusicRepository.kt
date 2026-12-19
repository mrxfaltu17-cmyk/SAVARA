package com.oai.svara

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/**
 * Searches Internet Archive for audio with an explicit reuse-friendly licence.
 * Svara only surfaces CC BY, CC BY-SA, CC0 and Public Domain Mark items.
 */
object FreeMusicRepository {
    fun search(query: String): List<MusicTrack> {
        val clean = query.trim().replace(Regex("[^A-Za-z0-9 ]"), " ")
            .replace(Regex("\\s+"), " ").take(90)
        require(clean.isNotBlank()) { "Enter an artist, song title, or style to search." }

        val lucene = "mediatype:audio AND licenseurl:http* AND (title:\"$clean\" OR creator:\"$clean\")"
        val encodedQuery = URLEncoder.encode(lucene, StandardCharsets.UTF_8.toString())
        val url = URL(
            "https://archive.org/advancedsearch.php?q=$encodedQuery" +
                "&fl%5B%5D=identifier&fl%5B%5D=title&fl%5B%5D=creator&fl%5B%5D=licenseurl" +
                "&sort%5B%5D=downloads+desc&rows=40&page=1&output=json"
        )
        val root = JSONObject(getText(url))
        val docs = root.optJSONObject("response")?.optJSONArray("docs")
            ?: return emptyList()

        return buildList {
            for (i in 0 until docs.length()) {
                val doc = docs.optJSONObject(i) ?: continue
                val identifier = doc.optString("identifier")
                val license = firstValue(doc.opt("licenseurl"))
                if (identifier.isBlank() || !isAllowedLicense(license)) continue
                val title = firstValue(doc.opt("title")).ifBlank { identifier }
                val creator = firstValue(doc.opt("creator")).ifBlank { "Internet Archive contributor" }
                add(MusicTrack(
                    id = "ia:$identifier",
                    title = title,
                    artist = creator,
                    source = "archive",
                    licenseUrl = license,
                    archiveIdentifier = identifier
                ))
            }
        }.distinctBy { it.archiveIdentifier }
    }

    /** Resolves an Archive item to a playable MP3 derivative. */
    fun resolveMp3(track: MusicTrack): MusicTrack {
        if (track.uri.isNotBlank()) return track
        require(track.source == "archive" && track.archiveIdentifier.isNotBlank()) {
            "This track does not have a downloadable source."
        }
        val root = JSONObject(getText(URL("https://archive.org/metadata/${track.archiveIdentifier}")))
        val files = root.optJSONArray("files") ?: error("No audio files were listed for this item.")
        var selectedName: String? = null
        var selectedScore = -1
        for (i in 0 until files.length()) {
            val file = files.optJSONObject(i) ?: continue
            val name = file.optString("name")
            val format = file.optString("format")
            if (!name.lowercase().endsWith(".mp3")) continue
            if (!format.contains("mp3", ignoreCase = true) && !name.lowercase().endsWith(".mp3")) continue
            val score = when {
                format.equals("VBR MP3", ignoreCase = true) -> 5
                format.equals("MP3", ignoreCase = true) -> 4
                format.contains("128kbps", ignoreCase = true) -> 3
                else -> 1
            }
            if (score > selectedScore) {
                selectedScore = score
                selectedName = name
            }
        }
        val fileName = selectedName ?: error("This item has no MP3 version available.")
        val encodedFile = Uri.encode(fileName)
        val streamUrl = "https://archive.org/download/${track.archiveIdentifier}/$encodedFile"
        return track.copy(uri = streamUrl, album = "Internet Archive")
    }

    fun enqueueDownload(context: Context, track: MusicTrack): Long {
        val target = track.downloadUrl.ifBlank { track.uri }
        require(target.startsWith("https://")) { "This track cannot be downloaded." }
        require(track.source == "archive" || track.source == "jamendo") { "Downloads are only offered for tracks whose licence allows it." }
        val safeTitle = "${track.artist} - ${track.title}".replace(Regex("[^A-Za-z0-9._ -]"), "_")
            .trim().take(90).ifBlank { "Svara-${track.id.takeLast(8)}" }
        val request = DownloadManager.Request(Uri.parse(target))
            .setTitle("$safeTitle.mp3")
            .setDescription("Free-licensed audio • ${track.artist}")
            .setMimeType("audio/mpeg")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setAllowedOverMetered(true)
            .setAllowedOverRoaming(false)
            .setDestinationInExternalPublicDir(Environment.DIRECTORY_MUSIC, "Svara/$safeTitle.mp3")
        val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        return manager.enqueue(request)
    }

    fun isAllowedLicense(licenseUrl: String): Boolean {
        val value = licenseUrl.lowercase()
        return value.startsWith("https://creativecommons.org/licenses/by/") ||
            value.startsWith("http://creativecommons.org/licenses/by/") ||
            value.startsWith("https://creativecommons.org/licenses/by-sa/") ||
            value.startsWith("http://creativecommons.org/licenses/by-sa/") ||
            value.startsWith("https://creativecommons.org/publicdomain/zero/") ||
            value.startsWith("http://creativecommons.org/publicdomain/zero/") ||
            value.startsWith("https://creativecommons.org/publicdomain/mark/") ||
            value.startsWith("http://creativecommons.org/publicdomain/mark/")
    }

    private fun firstValue(value: Any?): String = when (value) {
        null -> ""
        is String -> value
        is org.json.JSONArray -> if (value.length() > 0) value.optString(0) else ""
        else -> value.toString()
    }

    private fun getText(url: URL): String {
        val connection = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15_000
            readTimeout = 25_000
            setRequestProperty("User-Agent", "SvaraMusic/1.0 (Android music player)")
            setRequestProperty("Accept", "application/json")
        }
        try {
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val body = BufferedReader(InputStreamReader(stream, StandardCharsets.UTF_8)).use { it.readText() }
            if (code !in 200..299) error("Internet Archive returned HTTP $code")
            return body
        } finally {
            connection.disconnect()
        }
    }
}
