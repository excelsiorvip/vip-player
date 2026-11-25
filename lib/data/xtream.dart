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

  /// Downloads live categories + streams. The raw bytes are returned so that
  /// decoding happens in a background isolate.
  Future<(List<int>, List<int>)> fetchLiveRaw() async {
    final results = await Future.wait([
      _get(const {'action': 'get_live_categories'}),
      _get(const {'action': 'get_live_streams'}),
    ]);
    return (results[0] as List<int>, results[1] as List<int>);
  }
}

/// Runs in a background isolate.
List<Channel> decodeXtreamLive(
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
      final id = s['stream_id'];
      if (id == null) continue;
      final catId = '${s['category_id']}';
      final group = cats[catId] ?? 'Uncategorized';
      list.add((
        order[catId] ?? 1 << 30,
        i,
        Channel(
          '${s['name'] ?? 'Channel $id'}'.trim(),
          '$server/live/$u/$p/$id.ts',
          '${s['stream_icon'] ?? ''}',
          group,
        ),
      ));
    }
  }
  // Keep the provider's category order, then the stream order inside it.
  list.sort((a, b) => a.$1 != b.$1 ? a.$1 - b.$1 : a.$2 - b.$2);
  return [for (final e in list) e.$3];
}
