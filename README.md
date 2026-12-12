# HomeboxDroid

Native Android client (Kotlin, Jetpack Compose, Material 3) for a self-hosted
[Homebox](https://github.com/sysadminsmedia/homebox) server.

## Features
- Sign in with username/password or a Homebox API key; plain-HTTP LAN addresses work.
- Auto-detects the server API: legacy `/v1/items|locations|labels` or the 0.26+ unified `/v1/entities|tags`.
- Browse and search items; filter by location or label; pull-to-refresh.
- Item detail with photos; create/edit items; delete.
- Camera or gallery photos, uploaded as item attachments (downscaled, EXIF-rotated).
- Barcode/QR scanner (CameraX + ML Kit): Homebox QR labels (`.../a/000-001`), asset ids, serial/model numbers; scan into the serial field; create an item from an unknown code.
- Offline cache (Room). Creates/edits/photos are queued on the phone and pushed by WorkManager when the server is reachable.

## Build
1. Install Android Studio (Ladybug or newer) or JDK 17 + Android SDK (platform 35).
2. Open this folder in Android Studio and press Run, or:
   `./gradlew assembleDebug`  ->  `app/build/outputs/apk/debug/app-debug.apk`
3. Install on your phone (USB debugging, or copy the APK over).

## Use
Server address example: `http://192.168.1.10:3100` (your Homebox host and port).
The phone must be on the same network (or a VPN such as Tailscale) as the server.

## Notes
- Cleartext HTTP is enabled app-wide (`usesCleartextTraffic`) because LAN Homebox is normally HTTP.
- The auth token is stored in app-private SharedPreferences.
- This project was written without being compiled in the authoring environment; if Gradle reports a
  compile error, it will be small (an import or a signature) - send it back and it can be fixed quickly.
