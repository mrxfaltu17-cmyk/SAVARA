package com.oai.svara

import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata

/** A song from the phone's MediaStore or an openly licensed Internet Archive item. */
data class MusicTrack(
    val id: String,
    val title: String,
    val artist: String,
    val album: String = "",
    val durationMs: Long = 0L,
    val uri: String = "",
    val source: String = "local", // local | archive | audius | jamendo
    val licenseUrl: String = "",
    val archiveIdentifier: String = "",
    val artworkUrl: String = "",
    val downloadUrl: String = ""
) {
    fun toMediaItem(): MediaItem {
        val metadata = MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artist.ifBlank { "Unknown artist" })
            .setAlbumTitle(album)
            .build()
        return MediaItem.Builder()
            .setMediaId(id)
            .setUri(uri)
            .setMediaMetadata(metadata)
            .build()
    }
}
