import '../models.dart';

final _attr = RegExp(r'([a-zA-Z0-9\-_]+)="([^"]*)"');

/// Single pass M3U / M3U8 (#EXTINF) parser. Runs in a background isolate.
List<Channel> parseM3u(String text) {
  final out = <Channel>[];
  String? name;
  var logo = '';
  var group = '';
  String? extGrp;

  var start = 0;
  final len = text.length;
  while (start < len) {
    var end = text.indexOf('\n', start);
    if (end == -1) end = len;
    var line = text.substring(start, end).trim();
    start = end + 1;
    if (line.isEmpty) continue;

    if (line.startsWith('#EXTINF')) {
      logo = '';
      group = '';
      extGrp = null;
      // Display name is everything after the first comma that is not inside
      // quotes.
      var inQuote = false;
      var comma = -1;
      for (var i = 0; i < line.length; i++) {
        final c = line.codeUnitAt(i);
        if (c == 0x22) inQuote = !inQuote;
        if (c == 0x2C && !inQuote) {
          comma = i;
          break;
        }
      }
      final head = comma == -1 ? line : line.substring(0, comma);
      name = comma == -1 ? '' : line.substring(comma + 1).trim();
      String? tvgName;
      for (final m in _attr.allMatches(head)) {
        switch (m.group(1)!.toLowerCase()) {
          case 'tvg-logo':
            logo = m.group(2)!;
          case 'group-title':
            group = m.group(2)!;
          case 'tvg-name':
            tvgName = m.group(2);
        }
      }
      if (name.isEmpty) name = tvgName ?? 'Channel';
    } else if (line.startsWith('#EXTGRP:')) {
      extGrp = line.substring(8).trim();
    } else if (line.startsWith('#')) {
      continue;
    } else if (name != null) {
      final g = group.isNotEmpty ? group : (extGrp ?? '');
      out.add(Channel(name, line, logo, g.isEmpty ? 'Uncategorized' : g));
      name = null;
    } else {
      // Bare URL without #EXTINF.
      out.add(Channel(line.split('/').last, line, '', 'Uncategorized'));
    }
  }
  return out;
}
