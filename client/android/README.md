# ArchiveFlow for Android

A native Java Android client for watching videos from your own TubeArchivist server. Android 8.0+; targets Android 15.

## Features

- Connect using a server URL and API token, encrypted locally with Android Keystore.
- Browse videos, server playlists, and channels with paginated loading and authenticated thumbnails.
- Open a channel or playlist to browse its archived videos.
- Tap a video to play it and the remaining loaded videos. Long-press a video to add it to the queue.
- Queue dialog with jump-to-item, shuffle, and clear controls.
- Media3 video controls and background playback through a foreground MediaSessionService, including system media controls, audio focus, and pause on headphone disconnect.
- Hide the video using the Player button and continue listening. Playback also continues when leaving the app or locking the screen.

## Build

This delivery contains source code, not a compiled or device-tested APK. The authoring environment did not have an Android SDK or cached Android dependencies.

1. Install Android Studio with JDK 17 and Android SDK platform 35.
2. Open this folder in Android Studio. Use Gradle 8.11.1 with the included Android Gradle Plugin 8.9.2. If prompted for a local Gradle distribution, install Gradle 8.11.1 and select it.
3. Sync the project. In a terminal with Gradle available, run `gradle wrapper --gradle-version 8.11.1` to generate a standard wrapper, then `./gradlew assembleDebug lintDebug` (Windows: `gradlew.bat assembleDebug lintDebug`). Alternatively run `gradle assembleDebug lintDebug` directly.
4. Install `app/build/outputs/apk/debug/app-debug.apk` on a device.

The included GitHub Actions workflow builds a debug APK on push or manual dispatch when this folder is uploaded as the repository root. Download the APK artifact from that workflow after it succeeds. Debug APKs are for testing; configure your own signing key for a release build.

## Connect

Open Settings in the app. Enter the root URL of your reachable TubeArchivist server, optionally including its reverse proxy path. Copy the API token from TubeArchivist Settings → Application. Tap Save & connect. This app targets the TubeArchivist 0.5+ API layout; API changes may require adjustments.

For an emulator, `10.0.2.2` reaches the host machine. A physical phone needs a reachable LAN hostname/IP, VPN address, or HTTPS domain. A separate proxy login page or self-signed certificate is not supported. Android's normal certificate checks remain enabled. HTTP is allowed for local installations but exposes credentials and media on the network; prefer HTTPS.

## Scope and limitations

Playlists here means browsing and playing existing server playlists. Server playlist creation/editing, subscriptions, downloads, casting, picture-in-picture, and watch-progress synchronization are not implemented. Queues are held in memory and include only loaded pages; use Load more before playback for longer queues. Playlist order follows the API response. Background play is implemented but has not been exercised on a device. Device codec support determines which archived files play. Artwork failures show a placeholder; API and playback failures show errors. The in-app library uses a simple native scrolling list intended for moderately sized loaded pages.

## Manual acceptance checks

1. Correct URL/token loads videos, playlists, channels, and images. An invalid token shows an authentication error.
2. Open a channel and playlist; ensure only matching videos appear. Load another page and verify it appends without duplicates.
3. Tap a video; test seek, next/previous, pause/resume, and automatic next-item playback.
4. Lock the phone and switch apps; check audio continues and system controls work. Disconnect headphones and confirm playback pauses.
5. Hold a video to queue it; open Queue, jump, shuffle, and clear.
6. Change the server/token while playing; confirm playback stops and new requests use the new credentials.
7. Test unavailable server, expired token, unsupported media, and rotation.

## API references

- https://docs.tubearchivist.com/api/introduction/
- https://github.com/tubearchivist/tubearchivist/blob/develop/backend/video/serializers.py
- https://github.com/tubearchivist/tubearchivist/blob/develop/backend/channel/serializers.py
- https://github.com/tubearchivist/tubearchivist/blob/develop/backend/playlist/serializers.py
- https://developer.android.com/media/media3/session/background-playback
