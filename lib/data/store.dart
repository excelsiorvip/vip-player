import 'dart:convert';
import 'dart:io';
import 'dart:isolate';

import 'package:http/http.dart' as http;
import 'package:path_provider/path_provider.dart';
import 'package:shared_preferences/shared_preferences.dart';

import '../models.dart';
import 'm3u_parser.dart';
import 'xtream.dart';

/// Owns playlists, the on-disk channel cache, favourites and history.
///
/// Speed strategy: a playlist is downloaded and parsed once, in a background
/// isolate, then written to a compact JSON cache. Opening it later only reads
/// that cache (also off the UI thread), so lists appear almost instantly.
class Store {
  Store._(this._prefs, this._dir);

  static late Store instance;

  final SharedPreferences _prefs;
  final Directory _dir;
  final Map<String, ChannelData> _memory = {};

  static Future<void> init() async {
    final prefs = await SharedPreferences.getInstance();
    final dir = Directory('${(await getApplicationSupportDirectory()).path}/cache');
    await dir.create(recursive: true);
    instance = Store._(prefs, dir);
  }

  // ---------------------------------------------------------------- playlists

  List<Playlist> get playlists {
    final raw = _prefs.getString('playlists');
    if (raw == null) return [];
    return [for (final j in jsonDecode(raw) as List) Playlist.fromJson(j as Map<String, dynamic>)];
  }

  Future<void> _savePlaylists(List<Playlist> list) =>
      _prefs.setString('playlists', jsonEncode([for (final p in list) p.toJson()]));

  Future<void> upsertPlaylist(Playlist p) async {
    final list = playlists;
    final i = list.indexWhere((e) => e.id == p.id);
    if (i == -1) {
      list.add(p);
    } else {
      list[i] = p;
    }
    await _savePlaylists(list);
  }

  Future<void> deletePlaylist(String id) async {
    await _savePlaylists(playlists..removeWhere((e) => e.id == id));
    _memory.remove(id);
    final f = _cacheFile(id);
    if (await f.exists()) await f.delete();
    await _prefs.remove('fav_$id');
    await _prefs.remove('recent_$id');
  }

  // ----------------------------------------------------------------- channels

  File _cacheFile(String id) => File('${_dir.path}/$id.json');

  bool hasCache(String id) => _memory.containsKey(id) || _cacheFile(id).existsSync();

  /// Returns channels, from memory, then disk cache, then network.
  Future<ChannelData> load(Playlist p, {bool refresh = false}) async {
    if (!refresh) {
      final m = _memory[p.id];
      if (m != null) return m;
      final f = _cacheFile(p.id);
      if (await f.exists()) {
        final path = f.path;
        final data = await Isolate.run(() {
          final rows = jsonDecode(File(path).readAsStringSync()) as List;
          return ChannelData.build([for (final r in rows) Channel.fromRow(r as List)]);
        });
        return _memory[p.id] = data;
      }
    }
    final data = await _download(p);
    _memory[p.id] = data;
    p.updatedAt = DateTime.now().millisecondsSinceEpoch;
    p.channelCount = data.channels.length;
    await upsertPlaylist(p);
    return data;
  }

  Future<ChannelData> _download(Playlist p) async {
    final cachePath = _cacheFile(p.id).path;
    switch (p.type) {
      case PlaylistType.m3u:
        final res = await http
            .get(Uri.parse(p.url.trim()), headers: {'User-Agent': 'VIPPlayer/1.0'})
            .timeout(const Duration(seconds: 60));
        if (res.statusCode != 200) {
          throw Exception('Download failed (HTTP ${res.statusCode})');
        }
        final bytes = res.bodyBytes;
        return Isolate.run(() {
          final channels = parseM3u(utf8.decode(bytes, allowMalformed: true));
          if (channels.isEmpty) throw Exception('No channels found in this playlist');
          File(cachePath).writeAsStringSync(jsonEncode([for (final c in channels) c.toRow()]));
          return ChannelData.build(channels);
        });
      case PlaylistType.xtream:
        final client = XtreamClient(p.server, p.username, p.password);
        final (cats, streams) = await client.fetchLiveRaw();
        final server = client.server, user = p.username, pass = p.password;
        return Isolate.run(() {
          final channels = decodeXtreamLive(cats, streams, server, user, pass);
          if (channels.isEmpty) throw Exception('No live channels on this account');
          File(cachePath).writeAsStringSync(jsonEncode([for (final c in channels) c.toRow()]));
          return ChannelData.build(channels);
        });
    }
  }

  // --------------------------------------------------- favourites and history

  Set<String> favorites(String playlistId) => (_prefs.getStringList('fav_$playlistId') ?? const []).toSet();

  Future<void> toggleFavorite(String playlistId, String url) async {
    final s = favorites(playlistId);
    if (!s.remove(url)) s.add(url);
    await _prefs.setStringList('fav_$playlistId', s.toList());
  }

  List<String> recent(String playlistId) => _prefs.getStringList('recent_$playlistId') ?? const [];

  Future<void> addRecent(String playlistId, String url) async {
    final l = [url, ...recent(playlistId).where((e) => e != url)];
    await _prefs.setStringList('recent_$playlistId', l.take(30).toList());
  }
}
