import 'package:flutter_test/flutter_test.dart';
import 'package:vip_player/data/m3u_parser.dart';
import 'package:vip_player/models.dart';

void main() {
  test('parses EXTINF attributes, names and groups', () {
    const text =
        '#EXTM3U\n'
        '#EXTINF:-1 tvg-id="a" tvg-logo="http://x/a.png" group-title="News",Alpha, HD\n'
        'http://host/1.ts\n'
        '#EXTINF:-1 tvg-name="Beta",\n'
        '#EXTGRP:Sports\n'
        'http://host/2.m3u8\n'
        'http://host/bare.ts\n';
    final ch = parseM3u(text);
    expect(ch.length, 3);
    expect(ch[0].name, 'Alpha, HD');
    expect(ch[0].logo, 'http://x/a.png');
    expect(ch[0].group, 'News');
    expect(ch[1].name, 'Beta');
    expect(ch[1].group, 'Sports');
    expect(ch[2].group, 'Uncategorized');
    final d = ChannelData.build(ch);
    expect(d.groups, ['News', 'Sports', 'Uncategorized']);
  });

  test('parses 50k channels quickly', () {
    final b = StringBuffer('#EXTM3U\n');
    for (var i = 0; i < 50000; i++) {
      b.write('#EXTINF:-1 tvg-logo="http://l/$i.png" group-title="G${i % 40}",Channel $i\nhttp://h/$i.ts\n');
    }
    final sw = Stopwatch()..start();
    final ch = parseM3u(b.toString());
    sw.stop();
    expect(ch.length, 50000);
    // ignore: avoid_print
    print('parsed 50k in ${sw.elapsedMilliseconds} ms');
  });
}
