# VIP Player

A fast IPTV player for Android phones, tablets, Android TV and TV boxes.
Native Android: Kotlin, Jetpack Compose and ExoPlayer (Media3). There is no
processor-specific code, so **one APK installs on every device and emulator**
(ARM, ARM64, x86, x86_64), Android 5.0 and newer.

## Features
- Playlists from an **Xtream Codes login** or an **M3U link**.
- Home per playlist with **Live TV, Movies and Series**.
- **Fast lists**: downloaded and parsed once as a stream, saved as a compact cache, then opened from
  cache/memory. Lazy lists keep 50,000+ items smooth.
- Categories, All, Favorites (long-press or Menu key), Recently watched, search.
- Movies and Series as poster grids; series open to seasons and episodes.
- ExoPlayer: TS and HLS live streams, auto-reconnect on errors/stalls, audio and subtitle track picker,
  picture size (fit / zoom / stretch), seeking for movies and episodes.
- TV remote: D-pad focus everywhere. Player: Up/Down = channel, OK = info (pause for movies),
  Left/Right = seek 10 s (movies), Menu = audio/subtitles/picture/favorite.
- Touch: tap = info, swipe up/down = next/previous channel.

## Build
Every push to `main` builds `VIP-Player.apk` on GitHub Actions and publishes it to the **latest** release.
Locally: open in Android Studio, or `./gradlew assembleRelease`.

Builds are signed with the test key in `app/debug.keystore`, so new builds install over old ones.
For a private release key add repository secrets `KEYSTORE_BASE64` and `KEYSTORE_PASSWORD`
(alias `vipplayer`).

The earlier Flutter version is kept on the `flutter-version` branch.
