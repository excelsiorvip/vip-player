# VIP Player

A fast IPTV player for Android phones, tablets, Android TV and TV boxes.
Native Android: Kotlin, Jetpack Compose, ExoPlayer (Media3) and a second engine, VLC (libVLC).
Android 5.0 and newer. `VIP-Player.apk` works on every ARM phone, tablet and TV box; smaller
`VIP-Player-arm64-v8a.apk` and `VIP-Player-armeabi-v7a.apk` are built for each CPU type, and in-app updates download the one for the device.

## Features
- Playlists from an **Xtream Codes login** or an **M3U link**.
- Home per playlist with **Live TV, Movies and Series**.
- **Fast lists**: downloaded and parsed once as a stream, saved as a compact cache, then opened from
  cache/memory. Lazy lists keep 50,000+ items smooth.
- Categories, All, Favorites (long-press or Menu key), Recently watched, search.
- Movies and Series as poster grids; series open to seasons and episodes.
- ExoPlayer: TS and HLS live streams, auto-reconnect on errors/stalls, audio and subtitle track picker,
  picture size (fit / zoom / stretch), seeking for movies and episodes.
- **Two player engines**: ExoPlayer, and VLC for streams ExoPlayer cannot play (switches by itself in Auto).
- **Radio**, **downloads** of movies and episodes (pause and resume), **subtitles from the internet** (OpenSubtitles),
  **TV guide time correction**, **proxy** (HTTP or SOCKS), and categories you can arrange.
- TV remote: D-pad focus everywhere. Player: Up/Down = channel, OK = info (pause for movies),
  Left/Right = seek 10 s (movies), Menu = audio/subtitles/picture/favorite.
- Touch: tap = info, swipe up/down = next/previous channel.

## Build
Every push to `main` builds `VIP-Player.apk` and the two per-CPU APKs on GitHub Actions and publishes it to the **latest** release.
Locally: open in Android Studio, or `./gradlew assembleRelease`.

Builds are signed with the test key in `app/debug.keystore`, so new builds install over old ones.
Optional repository secret `OPENSUBTITLES_API_KEY` builds in a key for subtitles from the internet
(people can also enter their own in Settings).

For a private release key add repository secrets `KEYSTORE_BASE64` and `KEYSTORE_PASSWORD`
(alias `vipplayer`).

The earlier Flutter version is kept on the `flutter-version` branch.
