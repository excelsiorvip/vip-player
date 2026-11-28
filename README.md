# VIP Player

A fast IPTV player for Android phones, tablets and Android TV boxes, written in Flutter.
(Working name: change `appName` in `lib/main.dart` and `android:label` in the manifest.)

## Features (v0.2)
- Playlist home with **Live TV, Movies and Series** sections.
- Movies and Series as poster grids; series open to seasons and episodes; movies/episodes can seek
  (Left/Right = 10 s, OK = pause).
- Add a playlist with an **M3U link** or an **Xtream Codes login** (server, username, password).
- **Fast lists**: the playlist is downloaded and parsed once in a background isolate, saved as a compact
  cache, and opened from the cache afterwards. Lists use fixed-height lazy builders, so 50,000+ channels
  scroll smoothly. (Parsing 50k channels takes about 0.15 s.)
- Categories, All channels, Favorites (long-press a channel / Menu key), Recently watched, search.
- Live playback with libmpv (media_kit): plays TS, HLS and most codecs, auto-reconnect on errors/stalls,
  audio and subtitle track picker, picture size (fit / fill / stretch).
- TV remote support: D-pad focus everywhere; in the player Up/Down = change channel, OK = info,
  Menu = audio/subtitles. Swipe up/down on phones to change channel.

## Building
Every push to `main` builds the APKs on GitHub Actions and publishes them to the **latest** release.

Locally: `flutter pub get && flutter build apk --release`.

### Signing (so updates install over the old version)
Add two repository secrets: `KEYSTORE_BASE64` (base64 of a .jks with alias `vipplayer`) and
`KEYSTORE_PASSWORD`. Without them the build is signed with a throwaway debug key, and you may need to
uninstall before installing a newer build.

## Code map
- `lib/data/m3u_parser.dart` single-pass M3U parser
- `lib/data/xtream.dart` Xtream Codes API client
- `lib/data/store.dart` playlists, disk cache, favorites, history
- `lib/ui/` screens (home, add playlist, channels, player) and the remote-friendly `FocusTile`
