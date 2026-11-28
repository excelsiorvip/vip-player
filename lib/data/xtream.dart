import 'dart:convert';

import 'package:http/http.dart' as http;

import '../models.dart';

class XtreamException implements Exception {
  XtreamException(this.message);
  final String message;
  @override
  String toString() => message;
}

/// Minimal Xtream Codes API client (player_api.php).
class XtreamClient {
  XtreamClient(String server, this.username, this.password) : server = normalizeServer(server);

  final String server;
  final String username;
  final String password;

  static String normalizeServer(String s) {
    var v = s.trim();
    if (!v.startsWith('http://') && !v.startsWith('https://')) v = 'http://$v';
    while (v.endsWith('/')) {
      v = v.substring(0, v.length - 1);
    }
    return v;
  }

  Uri _api([Map<String, String> extra = const {}]) =>
      Uri.parse('$server/player_api.php')
          .replace(queryParameters: {'username': username, 'password': password, ...extra});

  Future<dynamic> _get(Map<String, String> extra) async {
    final res = await http
        .get(_api(extra), headers: {'User-Agent': 'VIPPlayer/1.0'})
        .timeout(const Duration(seconds: 40));
    if (res.statusCode != 200) {
      throw XtreamException('Server answered ${res.statusCode}');
    }
    return res.bodyBytes;
  }

  /// Checks the login. Throws [XtreamException] when it fails.
  Future<void> login() async {
    final bytes = await _get(const {});
    final dynamic j;
    try {
      j = jsonDecode(utf8.decode(bytes, allowMalformed: true));
    } catch (_) {
      throw XtreamException('Not an Xtream server (unexpected answer)');
    }
    final info = j is Map ? j['user_info'] : null;
    if (info is! Map || '${info['auth']}' != '1') {
      throw XtreamException('Wrong username or password');
    }
    final status = '${info['status'] ?? ''}';
    if (status.isNotEmpty && status.toLowerCase() != 'active') {
      throw XtreamException('Account status: $status');
    }
  }

  /// Downloads categories + items for one section. The raw bytes are
  /// returned so that decoding happens in a background isolate.
  Future<(List<int>, List<int>)> fetchRaw(ContentKind kind) async {
    final (cat, list) = switch (kind) {
      ContentKind.live => ('get_live_categories', 'get_live_streams'),
      ContentKind.movies => ('get_vod_categories', 'get_vod_streams'),
      ContentKind.series => ('get_series_categories', 'get_series'),
    };
    final results = await Future.wait([
      _get({'action': cat}),
      _get({'action': list}),
    ]);
    return (results[0] as List<int>, results[1] as List<int>);
  }

  /// Seasons and episodes of one series.
  Future<List<Season>> seriesInfo(String seriesId) async {
    final bytes = await _get({'action': 'get_series_info', 'series_id': seriesId});
    final j = jsonDecode(utf8.decode(bytes, allowMalformed: true));
    final eps = j is Map ? j['episodes'] : null;
    final u = Uri.encodeComponent(username);
    final p = Uri.encodeComponent(password);
    final cover = j is Map && j['info'] is Map ? '${j['info']['cover'] ?? ''}' : '';
    final seasons = <Season>[];
    void addSeason(String key, dynamic list) {
      if (list is! List) return;
      final episodes = <Channel>[];
      for (final e in list) {
        if (e is! Map || e['id'] == null) continue;
        final ext = '${e['container_extension'] ?? 'mp4'}';
        final num = e['episode_num'];
        final title = '${e['title'] ?? ''}'.trim();
        final img = e['info'] is Map ? '${e['info']['movie_image'] ?? ''}' : '';
        episodes.add(
          Channel(
            num != null ? 'E$num · $title' : title,
            '$server/series/$u/$p/${e['id']}.$ext',
            img.isEmpty ? cover : img,
            'Season $key',
          ),
        );
      }
      if (episodes.isNotEmpty) seasons.add(Season('Season $key', episodes));
    }

    if (eps is Map) {
      final keys = eps.keys.map((k) => '$k').toList()
        ..sort((a, b) => (int.tryParse(a) ?? 0).compareTo(int.tryParse(b) ?? 0));
      for (final k in keys) {
        addSeason(k, eps[k]);
      }
    } else if (eps is List) {
      for (var i = 0; i < eps.length; i++) {
        addSeason('${i + 1}', eps[i]);
      }
    }
    return seasons;
  }
}

/// Runs in a background isolate.
List<Channel> decodeXtream(
  ContentKind kind,
  List<int> categoriesBytes,
  List<int> streamsBytes,
  String server,
  String username,
  String password,
) {
  final cats = <String, String>{};
  final order = <String, int>{};
  final catJson = jsonDecode(utf8.decode(categoriesBytes, allowMalformed: true));
  if (catJson is List) {
    for (var i = 0; i < catJson.length; i++) {
      final c = catJson[i];
      if (c is Map) {
        final id = '${c['category_id']}';
        cats[id] = '${c['category_name'] ?? 'Uncategorized'}';
        order[id] = i;
      }
    }
  }
  final streams = jsonDecode(utf8.decode(streamsBytes, allowMalformed: true));
  final u = Uri.encodeComponent(username);
  final p = Uri.encodeComponent(password);
  final list = <(int, int, Channel)>[];
  if (streams is List) {
    for (var i = 0; i < streams.length; i++) {
      final s = streams[i];
      if (s is! Map) continue;
      final id = kind == ContentKind.series ? s['series_id'] : s['stream_id'];
      if (id == null) continue;
      final ext = '${s['container_extension'] ?? 'mp4'}';
      final url = switch (kind) {
        ContentKind.live => '$server/live/$u/$p/$id.ts',
        ContentKind.movies => '$server/movie/$u/$p/$id.$ext',
        ContentKind.series => 'series:$id',
      };
      final logo = '${s['stream_icon'] ?? s['cover'] ?? ''}';
      final catId = '${s['category_id']}';
      final group = cats[catId] ?? 'Uncategorized';
      list.add((
        order[catId] ?? 1 << 30,
        i,
        Channel('${s['name'] ?? 'Channel $id'}'.trim(), url, logo, group),
      ));
    }
  }
  // Keep the provider's category order, then the stream order inside it.
  list.sort((a, b) => a.$1 != b.$1 ? a.$1 - b.$1 : a.$2 - b.$2);
  return [for (final e in list) e.$3];
}
