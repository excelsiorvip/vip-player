import 'dart:convert';

import 'package:flutter_test/flutter_test.dart';
import 'package:vip_player/data/xtream.dart';
import 'package:vip_player/models.dart';

List<int> j(Object o) => utf8.encode(jsonEncode(o));

void main() {
  final cats = j([
    {'category_id': '2', 'category_name': 'Sports'},
    {'category_id': '1', 'category_name': 'News'},
  ]);

  test('live keeps category order and builds .ts URLs', () {
    final ch = decodeXtream(
      ContentKind.live,
      cats,
      j([
        {'name': 'N1', 'stream_id': 10, 'category_id': '1', 'stream_icon': 'http://i/n1.png'},
        {'name': 'S1', 'stream_id': 11, 'category_id': '2'},
      ]),
      'http://h:80',
      'u',
      'p',
    );
    expect(ch.map((c) => c.name), ['S1', 'N1']);
    expect(ch[1].url, 'http://h:80/live/u/p/10.ts');
    expect(ch[1].logo, 'http://i/n1.png');
  });

  test('movies use container extension, series use refs', () {
    final m = decodeXtream(
      ContentKind.movies,
      cats,
      j([
        {'name': 'Film', 'stream_id': 5, 'category_id': '1', 'container_extension': 'mkv'},
      ]),
      'http://h',
      'u',
      'p',
    );
    expect(m.single.url, 'http://h/movie/u/p/5.mkv');
    final s = decodeXtream(
      ContentKind.series,
      cats,
      j([
        {'name': 'Show', 'series_id': 7, 'category_id': '2', 'cover': 'http://c.jpg'},
      ]),
      'http://h',
      'u',
      'p',
    );
    expect(s.single.url, 'series:7');
    expect(isSeriesRef(s.single.url), isTrue);
    expect(s.single.logo, 'http://c.jpg');
  });
}
