package com.oai.svara

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Small local persistence layer for favourites and user-created playlists. */
object LibraryStore {
    private const val PREFS = "svara_library"
    private const val FAVOURITES = "favourites"
    private const val PLAYLISTS = "playlists"

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun favourites(context: Context): List<MusicTrack> = decodeTracks(prefs(context).getString(FAVOURITES, "[]"))

    fun isFavourite(context: Context, track: MusicTrack): Boolean =
        favourites(context).any { it.id == track.id }

    fun toggleFavourite(context: Context, track: MusicTrack): Boolean {
        val items = favourites(context).toMutableList()
        val existing = items.indexOfFirst { it.id == track.id }
        val nowFavourite = existing < 0
        if (nowFavourite) items.add(track) else items.removeAt(existing)
        prefs(context).edit().putString(FAVOURITES, encodeTracks(items)).apply()
        return nowFavourite
    }

    fun playlistNames(context: Context): List<String> {
        val json = readPlaylists(context)
        return buildList {
            val keys = json.keys()
            while (keys.hasNext()) add(keys.next())
        }.sorted()
    }

    fun createPlaylist(context: Context, name: String): Boolean {
        val clean = name.trim()
        if (clean.isBlank()) return false
        val json = readPlaylists(context)
        if (json.has(clean)) return false
        json.put(clean, JSONArray())
        savePlaylists(context, json)
        return true
    }

    fun playlist(context: Context, name: String): List<MusicTrack> =
        decodeTracks(readPlaylists(context).optJSONArray(name)?.toString())

    fun addToPlaylist(context: Context, name: String, track: MusicTrack) {
        val json = readPlaylists(context)
        val items = decodeTracks(json.optJSONArray(name)?.toString()).toMutableList()
        if (items.none { it.id == track.id }) items.add(track)
        json.put(name, JSONArray(encodeTracks(items)))
        savePlaylists(context, json)
    }

    fun removeFromPlaylist(context: Context, name: String, track: MusicTrack) {
        val json = readPlaylists(context)
        val items = decodeTracks(json.optJSONArray(name)?.toString()).filterNot { it.id == track.id }
        json.put(name, JSONArray(encodeTracks(items)))
        savePlaylists(context, json)
    }

    fun deletePlaylist(context: Context, name: String) {
        val json = readPlaylists(context)
        json.remove(name)
        savePlaylists(context, json)
    }

    private fun readPlaylists(context: Context): JSONObject =
        runCatching { JSONObject(prefs(context).getString(PLAYLISTS, "{}") ?: "{}") }
            .getOrElse { JSONObject() }

    private fun savePlaylists(context: Context, json: JSONObject) {
        prefs(context).edit().putString(PLAYLISTS, json.toString()).apply()
    }

    private fun encodeTracks(tracks: List<MusicTrack>): String = JSONArray().apply {
        tracks.forEach { track ->
            put(JSONObject().apply {
                put("id", track.id)
                put("title", track.title)
                put("artist", track.artist)
                put("album", track.album)
                put("duration", track.durationMs)
                put("uri", track.uri)
                put("source", track.source)
                put("license", track.licenseUrl)
                put("identifier", track.archiveIdentifier)
                put("artwork", track.artworkUrl)
                put("download", track.downloadUrl)
            })
        }
    }.toString()

    private fun decodeTracks(raw: String?): List<MusicTrack> = runCatching {
        val array = JSONArray(raw ?: "[]")
        buildList {
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                add(MusicTrack(
                    id = item.optString("id"),
                    title = item.optString("title", "Unknown title"),
                    artist = item.optString("artist", "Unknown artist"),
                    album = item.optString("album"),
                    durationMs = item.optLong("duration"),
                    uri = item.optString("uri"),
                    source = item.optString("source", "local"),
                    licenseUrl = item.optString("license"),
                    archiveIdentifier = item.optString("identifier"),
                    artworkUrl = item.optString("artwork"),
                    downloadUrl = item.optString("download")
                ))
            }
        }
    }.getOrElse { emptyList() }
}
