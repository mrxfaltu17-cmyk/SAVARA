# Svara Music — Android project

Svara is a free Android music hub with four clearly separated destinations:

1. **Spotify** — the Services tab opens search in the official Spotify Android app (or offers its Play Store listing). Spotify playback, accounts, ads and offline rules remain within Spotify.
2. **YouTube Music** — the Services tab opens search in the official YouTube Music Android app (or offers its Play Store listing). Playback remains within YouTube Music.
3. **Your phone's music library** — scans audio already stored on the device and plays supported local files inside Svara.
4. **Free-licensed independent music** — searches Internet Archive audio items and only displays items whose indexed licence is CC BY, CC BY-SA, CC0, or Public Domain Mark. Eligible MP3s can be streamed and saved as ordinary files to `Music/Svara/`.

The Spotify and YouTube Music buttons are provider hand-offs, not catalogue extraction. Svara does not download, cache, record, or re-stream Spotify/YouTube audio, and does not combine their streams or catalogues with its own player. This keeps provider content inside the provider's official service and respects the separate playback and licensing rules of each platform.

For eligible Internet Archive items, Svara resolves an MP3 derivative, streams it through Android Media3, and can save it as an ordinary MP3 in the device's public `Music/Svara/` folder using Android's Download Manager.

## Included features

- Provider hand-off screen with separate Spotify and YouTube Music search buttons. Enter a title, artist, album or playlist, then open that search in the relevant official app.
- Search for free-licensed audio by title, artist, or style.
- Stream supported Internet Archive MP3 tracks.
- Download eligible tracks to `Music/Svara/` (not an app-private offline cache).
- Scan and play music already stored on the phone.
- Background playback and Android media notification / lock-screen controls through Media3.
- Play/pause, previous/next, seek, shuffle, repeat-all and repeat-one.
- Favourites and user-created playlists.
- Queue view and playlist playback.

## Important catalogue and rights limits

Svara does **not** scrape Spotify, YouTube Music, JioSaavn, or other subscription catalogues; it does not bypass DRM, capture streams, or download copyrighted commercial releases without permission. Spotify and YouTube Music searches open inside their respective official apps; any subscription requirements, advertising, playback restrictions and offline features are controlled by those services. A free app cannot lawfully offer every commercial song as a transferable MP3 without the necessary licences. Internet Archive metadata is supplied by uploaders, so users should open and verify the original item and licence before redistribution or other reuse. CC BY and CC BY-SA tracks may require attribution and, for ShareAlike works, matching licence terms.

This project is a personal music hub, not a replacement for Spotify or YouTube Music. Spotify metadata/audio are not displayed or played inside Svara. The integration simply opens Spotify search in the official app. YouTube Music is handled the same way. The project does not include their licensed catalogues, proprietary recommendations, synced lyrics, account sync, or cross-device social features.

## Build an APK on Windows

Requirements:

- Windows 10 or 11.
- Android Studio installed (for its bundled JDK and Android SDK).
- Android SDK Platform 36, Android SDK Build-Tools 36.x, and Platform-Tools installed in SDK Manager.
- Internet access for the first build. The build script downloads the official Gradle 8.13 distribution and project dependencies.

Steps:

1. Install Android Studio from the official Android Developers site and complete the Setup Wizard.
2. In Android Studio, open **Tools > SDK Manager**. Install **Android SDK Platform 36**, **Android SDK Build-Tools 36.x**, and **Android SDK Platform-Tools**.
3. Extract the Svara project ZIP to a normal folder (for example, `C:\SvaraMusic`).
4. Double-click `BUILD-APK-WINDOWS.bat` in the extracted project folder. It locates the standard Android SDK path, uses Android Studio's bundled JDK, downloads Gradle 8.13 into `%LOCALAPPDATA%\SvaraBuild` if needed, and runs the debug build.
5. When it says `SUCCESS`, the installable debug APK will be `SVARA.apk` in the project folder.

The script builds with Gradle directly, so a separate Gradle installation is not required. The first run requires internet access for the Gradle distribution and Android/Kotlin/Media3 dependencies. If your SDK is installed in a non-standard location, set `ANDROID_HOME` to that folder before running the script.

The APK is debug-signed for personal installation. It is not a Play Store release.

## Build and install

After the APK is generated, copy `SVARA.apk` to your Android phone, open it, allow your file manager to install apps from that source when Android asks, and tap **Install**. On first launch, allow audio access so Svara can scan the phone's music library. Allow notifications to see playback controls in the notification shade / lock screen.

To work on the source inside Android Studio, use its Gradle settings to select the local Gradle 8.13 distribution downloaded to `%LOCALAPPDATA%\SvaraBuild\gradle-8.13` rather than choosing a missing project wrapper.

## Technical notes

- Package: `com.oai.svara`
- Application ID: `com.oai.svara`
- Minimum Android version: Android 8.0 (API 26)
- Compile / target SDK: 36
- Playback: AndroidX Media3 ExoPlayer + MediaSessionService 1.11.1
- Metadata search: Internet Archive Advanced Search API and Item Metadata API

## Data and privacy

- No account or sign-in is required.
- Favourites and playlists are stored locally in app preferences.
- Local audio is read from Android MediaStore after the user grants permission.
- Search terms and Internet Archive item requests are sent to `archive.org` when the Discover feature is used.
- If you tap a Spotify or YouTube Music button, the search query is passed in an Android app link to that official service. Svara does not receive playback audio from either service.
- No analytics or advertising SDK is included in this source project.

After a download completes, use **Library → Refresh** to rescan the phone. Downloaded MP3s can also be opened in any other music player because they are saved as regular files.

On Discover results, tap the licence line under a track to view its original Internet Archive item and the licence URL. Always follow any attribution and ShareAlike conditions shown on the source item.
