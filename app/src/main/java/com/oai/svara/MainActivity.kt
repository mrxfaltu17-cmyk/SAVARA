package com.oai.svara

import android.Manifest
import android.app.AlertDialog
import android.content.ComponentName
import android.content.ContentUris
import android.content.Intent
import android.content.Context
import android.content.pm.PackageManager
import android.database.Cursor
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class MainActivity : android.app.Activity() {
    private enum class Tab { DISCOVER, LIBRARY, SERVICES, PLAYLISTS, QUEUE }

    private val bg = 0xFF0B100D.toInt()
    private val panel = 0xFF151E19.toInt()
    private val panel2 = 0xFF1D2A23.toInt()
    private val accent = 0xFF7CE6B4.toInt()
    private val white = 0xFFF2F7F3.toInt()
    private val muted = 0xFF9BAAA0.toInt()
    private val danger = 0xFFFFA69D.toInt()

    private val io: ExecutorService = Executors.newFixedThreadPool(3)
    private val mainHandler = Handler(Looper.getMainLooper())
    private var controller: MediaController? = null
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var currentTab = Tab.DISCOVER
    private var localTracks: List<MusicTrack> = emptyList()
    private var discoverResults: List<MusicTrack> = emptyList()
    private var discoverMessage = "Loading trending music…"
    private var selectedPlaylist: String? = null
    private var showFavourites = false
    private var libraryFilter = ""
    private var shuffleOn = false
    private var repeatMode = Player.REPEAT_MODE_OFF
    private var pendingDownload: MusicTrack? = null
    private var homeStarted = false
    private val imageCache = object : android.util.LruCache<String, android.graphics.Bitmap>(60) {}

    private lateinit var root: LinearLayout
    private lateinit var contentHost: FrameLayout
    private lateinit var miniTitle: TextView
    private lateinit var miniArtist: TextView
    private lateinit var miniPlayButton: Button
    private lateinit var miniSeek: SeekBar
    private lateinit var shuffleButton: Button
    private lateinit var repeatButton: Button
    private var seeking = false

    private val progressUpdater = object : Runnable {
        override fun run() {
            updateMiniPlayer()
            mainHandler.postDelayed(this, 600)
        }
    }

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) = updateMiniPlayer()
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = updateMiniPlayer()
        override fun onPlaybackStateChanged(playbackState: Int) = updateMiniPlayer()
        override fun onRepeatModeChanged(repeatModeValue: Int) {
            repeatMode = repeatModeValue
            updateMiniPlayer()
        }
        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
            shuffleOn = shuffleModeEnabled
            updateMiniPlayer()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = 0xFF101713.toInt()
        window.navigationBarColor = 0xFF101713.toInt()
        buildShell()
        connectPlaybackService()
        checkAudioPermission()
        mainHandler.post(progressUpdater)
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(progressUpdater)
        controller?.removeListener(playerListener)
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
        controller = null
        io.shutdown()
        super.onDestroy()
    }

    private fun buildShell() {
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bg)
            setPadding(dp(16), dp(12), dp(16), dp(8))
        }
        root.addView(buildHeader())
        root.addView(buildTabs(), LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(14) })
        contentHost = FrameLayout(this)
        root.addView(contentHost, LinearLayout.LayoutParams(-1, 0, 1f).apply {
            topMargin = dp(14)
            bottomMargin = dp(10)
        })
        root.addView(buildMiniPlayer())
        if (Build.VERSION.SDK_INT >= 30) {
            root.setOnApplyWindowInsetsListener { view, insets ->
                val systemBars = insets.getInsets(android.view.WindowInsets.Type.systemBars())
                view.setPadding(dp(16), systemBars.top + dp(12), dp(16), systemBars.bottom + dp(8))
                insets
            }
        }
        setContentView(root)
        renderContent()
    }

    private fun buildHeader(): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        titleBox.addView(text("SVARA", 26, white, true).apply { letterSpacing = 0.12f })
        titleBox.addView(text("YOUR MUSIC, YOUR WAY", 9, muted, true).apply {
            letterSpacing = 0.10f
            setPadding(0, dp(2), 0, 0)
        })
        row.addView(titleBox, LinearLayout.LayoutParams(0, -2, 1f))
        val badge = text("FREE MUSIC", 10, accent, true).apply {
            setPadding(dp(11), dp(7), dp(11), dp(7))
            background = rounded(0xFF183326.toInt(), 30)
        }
        row.addView(badge)
        return row
    }

    private fun buildTabs(): View {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val tabs = listOf(
            Tab.DISCOVER to "DISCOVER",
            Tab.LIBRARY to "LIBRARY",
            Tab.SERVICES to "SERVICES",
            Tab.PLAYLISTS to "LISTS",
            Tab.QUEUE to "QUEUE"
        )
        tabs.forEach { (tab, label) ->
            val button = Button(this).apply {
                text = label
                textSize = 10f
                isAllCaps = false
                setTextColor(if (currentTab == tab) bg else muted)
                typeface = Typeface.DEFAULT_BOLD
                background = rounded(if (currentTab == tab) accent else panel, 14)
                setPadding(dp(1), 0, dp(1), 0)
                minHeight = dp(42)
                minimumHeight = dp(42)
                setOnClickListener {
                    currentTab = tab
                    selectedPlaylist = null
                    updateTabs(row)
                    renderContent()
                }
            }
            row.addView(button, LinearLayout.LayoutParams(0, dp(42), 1f).apply {
                if (tab != Tab.DISCOVER) marginStart = dp(5)
            })
        }
        return row
    }

    private fun updateTabs(row: LinearLayout? = null) {
        val tabsRow = row ?: (root.getChildAt(1) as? LinearLayout) ?: return
        val values = listOf(Tab.DISCOVER, Tab.LIBRARY, Tab.SERVICES, Tab.PLAYLISTS, Tab.QUEUE)
        for (i in 0 until minOf(tabsRow.childCount, values.size)) {
            val button = tabsRow.getChildAt(i) as? Button ?: continue
            val active = values[i] == currentTab
            button.setTextColor(if (active) bg else muted)
            button.background = rounded(if (active) accent else panel, 14)
        }
    }

    private fun buildMiniPlayer(): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(panel, 18)
            setPadding(dp(12), dp(9), dp(12), dp(8))
        }
        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val labels = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        miniTitle = text("Nothing playing", 13, white, true)
        miniArtist = text("Choose a track from Discover or Library", 11, muted)
        labels.addView(miniTitle)
        labels.addView(miniArtist.apply { setPadding(0, dp(2), 0, 0) })
        header.addView(labels, LinearLayout.LayoutParams(0, -2, 1f))
        val queue = smallButton("QUEUE", false) { showQueueDialog() }
        header.addView(queue)
        card.addView(header)

        miniSeek = SeekBar(this).apply {
            max = 1000
            progress = 0
            progressTintList = android.content.res.ColorStateList.valueOf(accent)
            thumbTintList = android.content.res.ColorStateList.valueOf(accent)
            setPadding(0, 0, 0, 0)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) = Unit
                override fun onStartTrackingTouch(seekBar: SeekBar?) { seeking = true }
                override fun onStopTrackingTouch(seekBar: SeekBar?) {
                    seeking = false
                    val duration = controller?.duration ?: 0L
                    if (duration > 0) controller?.seekTo((duration * ((seekBar?.progress ?: 0) / 1000f)).toLong())
                }
            })
        }
        card.addView(miniSeek, LinearLayout.LayoutParams(-1, dp(22)).apply { topMargin = dp(3) })

        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        shuffleButton = smallButton("SHUFFLE", false) {
            val c = controller ?: return@smallButton
            c.shuffleModeEnabled = !c.shuffleModeEnabled
            shuffleOn = c.shuffleModeEnabled
            updateMiniPlayer()
        }
        controls.addView(shuffleButton, LinearLayout.LayoutParams(0, dp(38), 1f))
        controls.addView(smallButton("⏮", false) { controller?.seekToPreviousMediaItem() }, LinearLayout.LayoutParams(dp(42), dp(38)))
        miniPlayButton = smallButton("▶", true) {
            val c = controller ?: return@smallButton
            if (c.isPlaying) c.pause() else c.play()
            updateMiniPlayer()
        }
        controls.addView(miniPlayButton, LinearLayout.LayoutParams(dp(52), dp(38)).apply { marginStart = dp(3); marginEnd = dp(3) })
        controls.addView(smallButton("⏭", false) { controller?.seekToNextMediaItem() }, LinearLayout.LayoutParams(dp(42), dp(38)))
        repeatButton = smallButton("REPEAT", false) {
            val c = controller ?: return@smallButton
            c.repeatMode = when (c.repeatMode) {
                Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                else -> Player.REPEAT_MODE_OFF
            }
            repeatMode = c.repeatMode
            updateMiniPlayer()
        }
        controls.addView(repeatButton, LinearLayout.LayoutParams(0, dp(38), 1f))
        card.addView(controls)
        return card
    }

    private fun connectPlaybackService() {
        val token = SessionToken(this, ComponentName(this, PlaybackService::class.java))
        val future = MediaController.Builder(this, token).buildAsync()
        controllerFuture = future
        future.addListener({
            try {
                val ready = future.get()
                controller = ready
                ready.addListener(playerListener)
                ready.repeatMode = repeatMode
                ready.shuffleModeEnabled = shuffleOn
                updateMiniPlayer()
            } catch (exception: Exception) {
                toast("The playback service could not be started.")
            }
        }, { command -> mainHandler.post(command) })
    }

    private fun checkAudioPermission() {
        val permission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO
        else Manifest.permission.READ_EXTERNAL_STORAGE
        if (checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) {
            loadLocalTracks()
        } else {
            requestPermissions(arrayOf(permission), 410)
        }
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 411)
        }
    }

    @Deprecated("Permission callback")
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 410 && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) loadLocalTracks()
        if (requestCode == 412) {
            val track = pendingDownload
            pendingDownload = null
            if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED && track != null) downloadTrack(track)
            else if (track != null) toast("Storage permission is needed to save this MP3.")
        }
    }

    private fun loadLocalTracks() {
        io.execute {
            val found = mutableListOf<MusicTrack>()
            val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            val projection = arrayOf(
                MediaStore.Audio.Media._ID,
                MediaStore.Audio.Media.TITLE,
                MediaStore.Audio.Media.ARTIST,
                MediaStore.Audio.Media.ALBUM,
                MediaStore.Audio.Media.DURATION
            )
            val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0"
            val sort = "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC"
            var cursor: Cursor? = null
            try {
                cursor = contentResolver.query(collection, projection, selection, null, sort)
                cursor?.use { c ->
                    val idColumn = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                    val titleColumn = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                    val artistColumn = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                    val albumColumn = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                    val durationColumn = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                    while (c.moveToNext()) {
                        val id = c.getLong(idColumn)
                        val songUri = ContentUris.withAppendedId(collection, id)
                        found.add(MusicTrack(
                            id = "local:$id",
                            title = c.getString(titleColumn) ?: "Unknown title",
                            artist = c.getString(artistColumn) ?: "Unknown artist",
                            album = c.getString(albumColumn) ?: "",
                            durationMs = c.getLong(durationColumn),
                            uri = songUri.toString(),
                            source = "local"
                        ))
                    }
                }
            } catch (_: Exception) {
                // The app still works with online free-licensed music when local access is unavailable.
            }
            mainHandler.post {
                localTracks = found
                if (currentTab == Tab.LIBRARY) renderContent()
            }
        }
    }

    private fun renderContent() {
        contentHost.removeAllViews()
        val view = when (currentTab) {
            Tab.DISCOVER -> buildDiscoverView()
            Tab.LIBRARY -> buildLibraryView()
            Tab.SERVICES -> buildServicesView()
            Tab.PLAYLISTS -> buildPlaylistsView()
            Tab.QUEUE -> buildQueueView()
        }
        contentHost.addView(view, FrameLayout.LayoutParams(-1, -1))
    }

    private fun pageContainer(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
    }

    private fun scrollPage(child: View): View = ScrollView(this).apply {
        isFillViewport = true
        clipToPadding = false
        setPadding(0, 0, 0, dp(12))
        addView(child)
    }

    private fun buildDiscoverView(): View {
        val page = pageContainer()
        page.addView(text("Find your next favourite", 21, white, true))
        page.addView(text("Stream millions of free tracks from Audius, Jamendo and the Internet Archive. Download the ones whose licence allows it.", 12, muted).apply {
            setPadding(0, dp(5), 0, dp(13))
        })
        if (!homeStarted) { homeStarted = true; loadHome() }
        val searchRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val input = EditText(this).apply {
            hint = "Search songs, artists, genres…"
            setHintTextColor(muted)
            setTextColor(white)
            textSize = 14f
            setSingleLine(true)
            background = rounded(panel2, 13)
            setPadding(dp(12), 0, dp(12), 0)
        }
        searchRow.addView(input, LinearLayout.LayoutParams(0, dp(48), 1f))
        searchRow.addView(smallButton("SEARCH", true) { searchFreeMusic(input.text.toString()) },
            LinearLayout.LayoutParams(dp(95), dp(48)).apply { marginStart = dp(8) })
        page.addView(searchRow)
        val keyState = if (Settings.jamendoKey(this).isBlank()) "Jamendo is OFF - tap to add your free key" else "Jamendo key saved - tap to change"
        page.addView(text(keyState, 10, accent, true).apply {
            setPadding(dp(2), dp(10), dp(2), dp(10))
            setOnClickListener { showJamendoKeyDialog() }
        })

        if (discoverMessage.isNotBlank()) {
            page.addView(text(discoverMessage, 12, if (discoverResults.isEmpty()) muted else accent).apply {
                setPadding(dp(2), dp(2), dp(2), dp(8))
            })
        }
        val results = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        discoverResults.forEach { track -> results.addView(trackCard(track, allowDownload = true)) }
        page.addView(results)
        return scrollPage(page)
    }

    /**
     * Provider integrations are intentionally hand-offs to each provider's own app.
     * Spotify's platform policy does not permit mixing Spotify streams/content with
     * streams/content from another provider inside a third-party player. YouTube
     * audio is likewise not extracted or downloaded by Svara.
     */
    private fun buildServicesView(): View {
        val page = pageContainer()
        page.addView(text("Search music services", 21, white, true))
        page.addView(text(
            "Search here, then continue playback in the official Spotify or YouTube Music app. " +
                "Their own accounts, ads, subscriptions and offline rules apply.",
            12, muted
        ).apply { setPadding(0, dp(5), 0, dp(13)) })

        val query = EditText(this).apply {
            hint = "Song, artist, album or playlist"
            setHintTextColor(muted)
            setTextColor(white)
            textSize = 14f
            setSingleLine(true)
            background = rounded(panel2, 13)
            setPadding(dp(12), 0, dp(12), 0)
        }
        page.addView(query, LinearLayout.LayoutParams(-1, dp(49)).apply { bottomMargin = dp(12) })

        page.addView(serviceCard(
            title = "Spotify",
            description = "Open Spotify search and play music in Spotify. Svara does not stream or cache Spotify audio.",
            buttonLabel = if (isAppInstalled("com.spotify.music")) "OPEN SPOTIFY" else "GET SPOTIFY FREE",
            action = { openSpotify(query.text.toString()) }
        ))
        page.addView(serviceCard(
            title = "YouTube Music",
            description = "Open YouTube Music search and play music in the official app. Svara does not extract or download YouTube audio.",
            buttonLabel = if (isAppInstalled("com.google.android.apps.youtube.music")) "OPEN YOUTUBE MUSIC" else "GET YOUTUBE MUSIC",
            action = { openYouTubeMusic(query.text.toString()) }
        ))

        page.addView(text("SVARA MUSIC LIBRARY", 10, accent, true).apply {
            letterSpacing = 0.08f
            setPadding(dp(2), dp(9), 0, dp(6))
        })
        page.addView(serviceCard(
            title = "Independent music",
            description = "Discover selected openly licensed and public-domain tracks. Eligible MP3s can be downloaded to Music/Svara.",
            buttonLabel = "BROWSE FREE MUSIC",
            action = {
                currentTab = Tab.DISCOVER
                updateTabs()
                renderContent()
            }
        ))
        page.addView(serviceCard(
            title = "Music on this phone",
            description = "Play MP3 and other supported audio files already saved on your Android device.",
            buttonLabel = "OPEN MY LIBRARY",
            action = {
                currentTab = Tab.LIBRARY
                updateTabs()
                renderContent()
            }
        ))
        page.addView(text(
            "Provider playback opens outside SVARA. Songs from Spotify or YouTube Music are not added to SVARA playlists or downloads.",
            10, muted
        ).apply { setPadding(dp(2), dp(10), dp(2), 0) })
        return scrollPage(page)
    }

    private fun serviceCard(title: String, description: String, buttonLabel: String, action: () -> Unit): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(panel, 16)
            setPadding(dp(13), dp(12), dp(13), dp(12))
        }
        card.addView(text(title, 16, white, true))
        card.addView(text(description, 11, muted).apply {
            setPadding(0, dp(4), 0, dp(10))
        })
        card.addView(smallButton(buttonLabel, true, action), LinearLayout.LayoutParams(-1, dp(41)))
        return card.apply {
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(9) }
        }
    }

    private fun isAppInstalled(packageName: String): Boolean = runCatching {
        if (Build.VERSION.SDK_INT >= 33) {
            packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            packageManager.getPackageInfo(packageName, 0)
        }
        true
    }.getOrDefault(false)

    private fun openSpotify(query: String) {
        val encoded = Uri.encode(query.trim())
        val spotifyUri = if (query.isBlank()) "spotify:" else "spotify:search:$encoded"
        if (isAppInstalled("com.spotify.music")) {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(spotifyUri)).apply {
                setPackage("com.spotify.music")
            }
            try {
                startActivity(intent)
            } catch (_: Exception) {
                openWebFallback("https://open.spotify.com/${if (query.isBlank()) "" else "search/${Uri.encode(query.trim())}"}")
            }
        } else {
            showInstallPrompt("Spotify", "com.spotify.music", "https://open.spotify.com/")
        }
    }

    private fun openYouTubeMusic(query: String) {
        val searchUrl = if (query.isBlank()) "https://music.youtube.com/"
            else "https://music.youtube.com/search?q=${Uri.encode(query.trim())}"
        if (isAppInstalled("com.google.android.apps.youtube.music")) {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(searchUrl)).apply {
                setPackage("com.google.android.apps.youtube.music")
            }
            try {
                startActivity(intent)
            } catch (_: Exception) {
                openWebFallback(searchUrl)
            }
        } else {
            showInstallPrompt("YouTube Music", "com.google.android.apps.youtube.music", "https://music.youtube.com/")
        }
    }

    private fun showInstallPrompt(appName: String, packageName: String, fallbackUrl: String) {
        AlertDialog.Builder(this)
            .setTitle("Get $appName")
            .setMessage("$appName is not installed. Install the official app to search and play music there.")
            .setNegativeButton("CANCEL", null)
            .setPositiveButton("OPEN PLAY STORE") { _, _ ->
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$packageName")))
                } catch (_: Exception) {
                    openWebFallback("https://play.google.com/store/apps/details?id=$packageName")
                }
            }
            .setNeutralButton("OPEN WEBSITE") { _, _ -> openWebFallback(fallbackUrl) }
            .show()
    }

    private fun openWebFallback(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: Exception) {
            toast("No browser is available to open this service.")
        }
    }

    private fun loadHome() {
        Thread {
            val key = Settings.jamendoKey(this)
            val lists = runSources(
                { AudiusCatalog.trending() },
                { if (key.isNotBlank()) JamendoCatalog.popular(key) else emptyList() }
            )
            mainHandler.post {
                discoverResults = lists.first
                discoverMessage = if (lists.first.isEmpty()) (lists.second.ifBlank { "Nothing to show yet. Check your internet connection." })
                else "Trending now. Search above for anything else."
                if (currentTab == Tab.DISCOVER) renderContent()
            }
        }.start()
    }

    /** Runs the given loaders in parallel; returns interleaved tracks and a combined error note. */
    private fun runSources(vararg loaders: () -> List<MusicTrack>): Pair<List<MusicTrack>, String> {
        val pool = Executors.newFixedThreadPool(loaders.size)
        val futures = loaders.map { l -> pool.submit<List<MusicTrack>> { l() } }
        val lists = mutableListOf<List<MusicTrack>>()
        var error = ""
        futures.forEach { f ->
            try { lists.add(f.get()) } catch (e: Exception) { error = e.cause?.message ?: e.message ?: "A source failed" }
        }
        pool.shutdown()
        val merged = ArrayList<MusicTrack>()
        var n = 0
        while (lists.any { n < it.size }) { lists.forEach { if (n < it.size) merged.add(it[n]) }; n++ }
        return merged.distinctBy { it.id } to (if (merged.isEmpty() && error.isNotBlank()) "Could not load music: $error" else "")
    }

    private fun searchFreeMusic(query: String) {
        if (query.isBlank()) {
            toast("Enter a song title, artist or style.")
            return
        }
        discoverMessage = "Searching…"
        discoverResults = emptyList()
        renderContent()
        Thread {
            val key = Settings.jamendoKey(this)
            val result = runSources(
                { AudiusCatalog.search(query.trim()) },
                { if (key.isNotBlank()) JamendoCatalog.search(key, query.trim()) else emptyList() },
                { FreeMusicRepository.search(query) }
            )
            mainHandler.post {
                discoverResults = result.first
                discoverMessage = when {
                    result.first.isNotEmpty() -> "${result.first.size} results. Tap a source line for licence details."
                    result.second.isNotBlank() -> result.second
                    else -> "No tracks found. Try a broader search."
                }
                renderContent()
            }
        }.start()
    }

    private fun showJamendoKeyDialog() {
        val input = EditText(this).apply {
            hint = "Jamendo client id"
            setText(Settings.jamendoKey(this@MainActivity))
            setSingleLine(true)
            setPadding(dp(20), dp(12), dp(20), dp(12))
        }
        AlertDialog.Builder(this)
            .setTitle("Jamendo key")
            .setMessage("Jamendo has hundreds of thousands of free tracks with downloads, but needs a free key. Register at devportal.jamendo.com, create an app, and paste its Client ID here.")
            .setView(input)
            .setPositiveButton("SAVE") { _, _ ->
                Settings.setJamendoKey(this, input.text.toString())
                homeStarted = false
                discoverMessage = "Loading trending music…"
                renderContent()
            }
            .setNeutralButton("GET KEY") { _, _ ->
                runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://devportal.jamendo.com"))) }
            }
            .setNegativeButton("CANCEL", null)
            .show()
    }

    private fun loadArtwork(url: String, view: android.widget.ImageView) {
        if (url.isBlank()) return
        imageCache.get(url)?.let { view.setImageBitmap(it); return }
        view.tag = url
        io.execute {
            val bmp = runCatching {
                java.net.URL(url).openStream().use { android.graphics.BitmapFactory.decodeStream(it) }
            }.getOrNull() ?: return@execute
            imageCache.put(url, bmp)
            mainHandler.post { if (view.tag == url) view.setImageBitmap(bmp) }
        }
    }

    private fun buildLibraryView(): View {
        val page = pageContainer()
        page.addView(text("Your music", 21, white, true))
        page.addView(text("Songs already saved on this phone are listed here.", 12, muted).apply {
            setPadding(0, dp(5), 0, dp(12))
        })
        val tools = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        tools.addView(smallButton(if (showFavourites) "ALL SONGS" else "♥ FAVOURITES", false) {
            showFavourites = !showFavourites
            renderContent()
        }, LinearLayout.LayoutParams(0, dp(42), 1f))
        tools.addView(smallButton("REFRESH", false) { loadLocalTracks(); toast("Refreshing your music library…") },
            LinearLayout.LayoutParams(dp(105), dp(42)).apply { marginStart = dp(7) })
        page.addView(tools)
        val filter = EditText(this).apply {
            hint = "Filter your library"
            setHintTextColor(muted)
            setTextColor(white)
            textSize = 13f
            setSingleLine(true)
            background = rounded(panel2, 12)
            setPadding(dp(12), 0, dp(12), 0)
            setText(libraryFilter)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    libraryFilter = s?.toString().orEmpty()
                    renderLibraryTracks(libraryListHost, filteredLibraryTracks())
                }
                override fun afterTextChanged(s: Editable?) = Unit
            })
        }
        page.addView(filter, LinearLayout.LayoutParams(-1, dp(44)).apply { topMargin = dp(8); bottomMargin = dp(9) })
        libraryListHost = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        page.addView(libraryListHost)
        renderLibraryTracks(libraryListHost, filteredLibraryTracks())
        return scrollPage(page)
    }

    private lateinit var libraryListHost: LinearLayout

    private fun filteredLibraryTracks(): List<MusicTrack> {
        val all = if (showFavourites) LibraryStore.favourites(this) else localTracks
        val query = libraryFilter.trim().lowercase()
        return if (query.isBlank()) all else all.filter {
            it.title.lowercase().contains(query) || it.artist.lowercase().contains(query) || it.album.lowercase().contains(query)
        }
    }

    private fun renderLibraryTracks(host: LinearLayout, tracks: List<MusicTrack>) {
        host.removeAllViews()
        if (tracks.isEmpty()) {
            val message = if (showFavourites) "No favourites yet. Tap ♥ on any track to save it here."
            else if (localTracks.isEmpty()) "No music found yet. Add audio files to your phone, allow music access, then tap Refresh."
            else "No tracks match this filter."
            host.addView(emptyState(message))
            return
        }
        tracks.forEach { host.addView(trackCard(it, allowDownload = false)) }
    }

    private fun buildPlaylistsView(): View {
        val page = pageContainer()
        val heading = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        heading.addView(text(if (selectedPlaylist == null) "Your playlists" else selectedPlaylist!!, 21, white, true),
            LinearLayout.LayoutParams(0, -2, 1f))
        if (selectedPlaylist == null) {
            heading.addView(smallButton("+ NEW", true) { createPlaylistDialog() })
        } else {
            heading.addView(smallButton("← BACK", false) { selectedPlaylist = null; renderContent() })
        }
        page.addView(heading)
        page.addView(text("Make collections from your local tracks and free-licensed discoveries.", 12, muted).apply {
            setPadding(0, dp(5), 0, dp(12))
        })

        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        if (selectedPlaylist == null) {
            val names = LibraryStore.playlistNames(this)
            if (names.isEmpty()) {
                list.addView(emptyState("No playlists yet. Create one, then use the + button beside any track."))
            } else {
                names.forEach { name ->
                    val tracks = LibraryStore.playlist(this, name)
                    val card = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        background = rounded(panel, 15)
                        setPadding(dp(13), dp(12), dp(9), dp(12))
                    }
                    val info = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                    info.addView(text(name, 15, white, true))
                    info.addView(text("${tracks.size} tracks", 11, muted).apply { setPadding(0, dp(3), 0, 0) })
                    card.addView(info, LinearLayout.LayoutParams(0, -2, 1f))
                    card.addView(smallButton("OPEN", false) { selectedPlaylist = name; renderContent() })
                    card.addView(smallButton("▶", true) { playTracks(tracks) }.apply {
                        layoutParams = LinearLayout.LayoutParams(dp(44), dp(38)).apply { marginStart = dp(5) }
                    })
                    list.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
                }
            }
        } else {
            val tracks = LibraryStore.playlist(this, selectedPlaylist!!)
            val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            actions.addView(smallButton("PLAY ALL", true) { playTracks(tracks) }, LinearLayout.LayoutParams(0, dp(42), 1f))
            actions.addView(smallButton("DELETE", false) {
                AlertDialog.Builder(this@MainActivity).setMessage("Delete playlist ‘${selectedPlaylist}’?")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Delete") { _, _ ->
                        LibraryStore.deletePlaylist(this@MainActivity, selectedPlaylist!!)
                        selectedPlaylist = null
                        renderContent()
                    }.show()
            }, LinearLayout.LayoutParams(dp(92), dp(42)).apply { marginStart = dp(7) })
            list.addView(actions, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(9) })
            if (tracks.isEmpty()) list.addView(emptyState("This playlist is empty. Add tracks using the + button on a song."))
            tracks.forEach { track ->
                list.addView(trackCard(track, allowDownload = track.source == "archive", playlistName = selectedPlaylist))
            }
        }
        page.addView(list)
        if (selectedPlaylist == null) {
            page.addView(text("Tip: use the + button on a track in Discover or Library to add it to a playlist.", 11, muted).apply {
                setPadding(dp(2), dp(12), dp(2), 0)
            })
        }
        return scrollPage(page)
    }

    private fun buildQueueView(): View {
        val page = pageContainer()
        page.addView(text("Up next", 21, white, true))
        page.addView(text("The current playback queue on this device.", 12, muted).apply {
            setPadding(0, dp(5), 0, dp(12))
        })
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val c = controller
        if (c == null || c.mediaItemCount == 0) {
            list.addView(emptyState("Your queue is empty. Start a song or playlist to see it here."))
        } else {
            for (i in 0 until c.mediaItemCount) {
                val item = c.getMediaItemAt(i)
                val title = item.mediaMetadata.title?.toString() ?: "Unknown title"
                val artist = item.mediaMetadata.artist?.toString() ?: "Unknown artist"
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    background = rounded(if (i == c.currentMediaItemIndex) panel2 else panel, 13)
                    setPadding(dp(12), dp(10), dp(12), dp(10))
                }
                row.addView(text("${if (i == c.currentMediaItemIndex) "NOW PLAYING · " else ""}$title", 13, white, true))
                row.addView(text(artist, 11, muted).apply { setPadding(0, dp(3), 0, 0) })
                list.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(7) })
            }
        }
        page.addView(list)
        return scrollPage(page)
    }

    private fun trackCard(track: MusicTrack, allowDownload: Boolean, playlistName: String? = null): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(panel, 15)
            setPadding(dp(12), dp(11), dp(12), dp(10))
        }
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val art = android.widget.ImageView(this).apply {
            scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
            background = rounded(panel2, 8)
            clipToOutline = true
        }
        if (track.artworkUrl.isNotBlank()) {
            top.addView(art, LinearLayout.LayoutParams(dp(56), dp(56)).apply { marginEnd = dp(12) })
            loadArtwork(track.artworkUrl, art)
        }
        val textCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        top.addView(textCol, LinearLayout.LayoutParams(0, -2, 1f))
        card.addView(top)
        textCol.addView(text(track.title, 14, white, true).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END })
        textCol.addView(text(track.artist.ifBlank { "Unknown artist" }, 11, muted).apply {
            setPadding(0, dp(3), 0, dp(2))
        })
        val meta = when {
            track.source == "audius" -> "AUDIUS · STREAM ONLY · TAP FOR SOURCE"
            track.source == "jamendo" -> "JAMENDO · ${licenseLabel(track.licenseUrl)} · TAP FOR SOURCE"
            track.source == "archive" -> "FREE-LICENSED · ${licenseLabel(track.licenseUrl)} · TAP FOR SOURCE"
            track.album.isNotBlank() -> track.album
            else -> "ON THIS DEVICE"
        }
        card.addView(text(meta, 9, accent, true).apply {
            letterSpacing = 0.04f
            setPadding(0, dp(8), 0, dp(8))
            if (track.source != "local") setOnClickListener { showSourceInfo(track) }
        })
        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        actions.addView(smallButton("▶ PLAY", true) { playTrack(track) }, LinearLayout.LayoutParams(0, dp(37), 1f))
        actions.addView(smallButton(if (LibraryStore.isFavourite(this@MainActivity, track)) "♥" else "♡", false) {
            val now = LibraryStore.toggleFavourite(this@MainActivity, track)
            toast(if (now) "Added to favourites" else "Removed from favourites")
            if (currentTab == Tab.LIBRARY && showFavourites) renderContent() else if (currentTab == Tab.PLAYLISTS) renderContent()
        }, LinearLayout.LayoutParams(dp(43), dp(37)).apply { marginStart = dp(5) })
        actions.addView(smallButton("+", false) { showPlaylistPicker(track) },
            LinearLayout.LayoutParams(dp(43), dp(37)).apply { marginStart = dp(5) })
        if (allowDownload && (track.source == "archive" || track.downloadUrl.isNotBlank())) {
            actions.addView(smallButton("↓", false) { downloadTrack(track) },
                LinearLayout.LayoutParams(dp(43), dp(37)).apply { marginStart = dp(5) })
        }
        if (playlistName != null) {
            actions.addView(smallButton("REMOVE", false) {
                LibraryStore.removeFromPlaylist(this@MainActivity, playlistName, track)
                renderContent()
            }, LinearLayout.LayoutParams(dp(75), dp(37)).apply { marginStart = dp(5) })
        }
        card.addView(actions)
        return card.apply {
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }
        }
    }

    private fun playTrack(track: MusicTrack) {
        if (track.source == "archive" && track.uri.isBlank()) {
            toast("Preparing the track…")
            io.execute {
                try {
                    val resolved = FreeMusicRepository.resolveMp3(track)
                    mainHandler.post { playResolved(resolved) }
                } catch (exception: Exception) {
                    mainHandler.post { toast(exception.message ?: "This track could not be opened.") }
                }
            }
        } else {
            playResolved(track)
        }
    }

    private fun playResolved(track: MusicTrack) {
        val c = controller
        if (c == null) {
            toast("Player is still starting. Please try again.")
            return
        }
        try {
            c.setMediaItem(track.toMediaItem())
            c.prepare()
            c.play()
            updateMiniPlayer()
        } catch (exception: Exception) {
            toast("Could not play this track: ${exception.message ?: "unsupported audio"}")
        }
    }

    private fun playTracks(tracks: List<MusicTrack>) {
        if (tracks.isEmpty()) {
            toast("This playlist is empty.")
            return
        }
        toast("Preparing playlist…")
        io.execute {
            try {
                val resolved = tracks.map { track ->
                    if (track.source == "archive" && track.uri.isBlank()) FreeMusicRepository.resolveMp3(track) else track
                }
                mainHandler.post {
                    val c = controller
                    if (c == null) {
                        toast("Player is still starting. Please try again.")
                    } else {
                        c.setMediaItems(resolved.map { it.toMediaItem() })
                        c.prepare()
                        c.play()
                        updateMiniPlayer()
                    }
                }
            } catch (exception: Exception) {
                mainHandler.post { toast(exception.message ?: "A playlist track could not be opened.") }
            }
        }
    }

    private fun downloadTrack(track: MusicTrack) {
        if (Build.VERSION.SDK_INT <= 28 && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            pendingDownload = track
            requestPermissions(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), 412)
            return
        }
        toast("Preparing download…")
        io.execute {
            try {
                val resolved = if (track.source == "archive") FreeMusicRepository.resolveMp3(track) else track
                val id = FreeMusicRepository.enqueueDownload(this, resolved)
                mainHandler.post { toast("Download started. Saved to Music/Svara when complete.") }
            } catch (exception: Exception) {
                mainHandler.post { toast(exception.message ?: "Download could not be started.") }
            }
        }
    }

    private fun showSourceInfo(track: MusicTrack) {
        val sourceUrl = when (track.source) {
            "jamendo" -> "https://www.jamendo.com/track/${track.id.removePrefix("jm:")}"
            "audius" -> "https://audius.co/search/${Uri.encode(track.title)}"
            else -> "https://archive.org/details/${track.archiveIdentifier}"
        }
        AlertDialog.Builder(this)
            .setTitle(track.title)
            .setMessage(
                "Creator / artist: ${track.artist}\n\n" +
                    "Licence: ${if (track.licenseUrl.isBlank()) "Set by the artist on ${track.source.replaceFirstChar { it.uppercase() }} (streaming only)" else licenseLabel(track.licenseUrl)}\n${track.licenseUrl}\n\n" +
                    "Original item: $sourceUrl\n\n" +
                    "Check the original item for full attribution and licence conditions before sharing or reusing the file."
            )
            .apply {
                if (track.licenseUrl.isNotBlank()) setNeutralButton("OPEN LICENCE") { _, _ ->
                    runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(track.licenseUrl))) }
                        .onFailure { toast("No browser is available to open the licence.") }
                }
            }
            .setPositiveButton("OPEN SOURCE") { _, _ ->
                runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(sourceUrl))) }
                    .onFailure { toast("No browser is available to open the source.") }
            }
            .setNegativeButton("CLOSE", null)
            .show()
    }

    private fun createPlaylistDialog() {
        val input = EditText(this).apply {
            hint = "Playlist name"
            setSingleLine(true)
        }
        AlertDialog.Builder(this)
            .setTitle("Create playlist")
            .setView(input)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Create") { _, _ ->
                val name = input.text.toString().trim()
                if (LibraryStore.createPlaylist(this, name)) renderContent()
                else toast("Enter a new playlist name.")
            }
            .show()
    }

    private fun showPlaylistPicker(track: MusicTrack) {
        val names = LibraryStore.playlistNames(this)
        if (names.isEmpty()) {
            AlertDialog.Builder(this)
                .setMessage("You haven't created a playlist yet.")
                .setNegativeButton("Close", null)
                .setPositiveButton("Create playlist") { _, _ -> createPlaylistDialog() }
                .show()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Add to playlist")
            .setItems(names.toTypedArray()) { _, which ->
                val name = names[which]
                LibraryStore.addToPlaylist(this, name, track)
                toast("Added to $name")
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showQueueDialog() {
        val c = controller
        if (c == null || c.mediaItemCount == 0) {
            toast("Queue is empty.")
            return
        }
        val items = (0 until c.mediaItemCount).map { index ->
            val item = c.getMediaItemAt(index)
            val title = item.mediaMetadata.title?.toString() ?: "Unknown title"
            val artist = item.mediaMetadata.artist?.toString() ?: "Unknown artist"
            "${if (index == c.currentMediaItemIndex) "▶ " else ""}$title — $artist"
        }
        AlertDialog.Builder(this)
            .setTitle("Up next")
            .setItems(items.toTypedArray()) { _, which -> c.seekToDefaultPosition(which); c.play() }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun updateMiniPlayer() {
        if (!::miniTitle.isInitialized) return
        val c = controller
        val item = c?.currentMediaItem
        miniTitle.text = item?.mediaMetadata?.title?.toString() ?: "Nothing playing"
        miniArtist.text = item?.mediaMetadata?.artist?.toString() ?: "Choose a track from Discover or Library"
        miniPlayButton.text = if (c?.isPlaying == true) "Ⅱ" else "▶"
        shuffleButton.text = if (c?.shuffleModeEnabled == true) "SHUFFLE ON" else "SHUFFLE"
        shuffleButton.setTextColor(if (c?.shuffleModeEnabled == true) accent else muted)
        repeatButton.text = when (c?.repeatMode ?: Player.REPEAT_MODE_OFF) {
            Player.REPEAT_MODE_ALL -> "REPEAT ALL"
            Player.REPEAT_MODE_ONE -> "REPEAT ONE"
            else -> "REPEAT"
        }
        repeatButton.setTextColor(if ((c?.repeatMode ?: Player.REPEAT_MODE_OFF) == Player.REPEAT_MODE_OFF) muted else accent)
        if (!seeking) {
            val duration = c?.duration ?: 0L
            val position = c?.currentPosition ?: 0L
            miniSeek.progress = if (duration > 0L) ((position.toFloat() / duration) * 1000).toInt().coerceIn(0, 1000) else 0
        }
    }

    private fun licenseLabel(url: String): String = when {
        url.contains("publicdomain/zero") -> "CC0"
        url.contains("publicdomain/mark") -> "PUBLIC DOMAIN"
        Regex("creativecommons.org/licenses/([a-z-]+)/").find(url) != null ->
            "CC " + Regex("creativecommons.org/licenses/([a-z-]+)/").find(url)!!.groupValues[1].uppercase()
        else -> "OPEN LICENCE"
    }

    private fun emptyState(message: String): View = TextView(this).apply {
        text = message
        textSize = 12f
        setTextColor(muted)
        gravity = Gravity.CENTER
        setPadding(dp(18), dp(24), dp(18), dp(24))
        background = rounded(panel, 15)
    }

    private fun text(value: String, size: Int, color: Int, bold: Boolean = false): TextView = TextView(this).apply {
        text = value
        textSize = size.toFloat()
        setTextColor(color)
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    private fun smallButton(label: String, primary: Boolean, action: () -> Unit): Button = Button(this).apply {
        text = label
        textSize = 10f
        isAllCaps = false
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(if (primary) bg else muted)
        background = rounded(if (primary) accent else panel2, 12)
        minHeight = dp(37)
        minimumHeight = dp(37)
        minWidth = 0
        setPadding(dp(4), 0, dp(4), 0)
        setOnClickListener { action() }
    }

    private fun rounded(color: Int, radiusDp: Int): GradientDrawable = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radiusDp).toFloat()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
}
