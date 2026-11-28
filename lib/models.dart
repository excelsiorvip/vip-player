// Core data types. Kept deliberately small so that tens of thousands of
// channels stay cheap in memory and fast to (de)serialise.

enum PlaylistType { m3u, xtream }

class Playlist {
  Playlist({
    required this.id,
    required this.name,
    required this.type,
    this.url = '',
    this.server = '',
    this.username = '',
    this.password = '',
    this.updatedAt,
    this.channelCount,
  });

  final String id;
  String name;
  final PlaylistType type;
  String url; // M3U
  String server; // Xtream
  String username;
  String password;
  int? updatedAt; // epoch millis of the last successful download
  int? channelCount;

  Map<String, dynamic> toJson() => {
    'id': id,
    'name': name,
    'type': type.name,
    'url': url,
    'server': server,
    'username': username,
    'password': password,
    'updatedAt': updatedAt,
    'channelCount': channelCount,
  };

  factory Playlist.fromJson(Map<String, dynamic> j) => Playlist(
    id: j['id'] as String,
    name: j['name'] as String? ?? 'Playlist',
    type: PlaylistType.values.byName(j['type'] as String? ?? 'm3u'),
    url: j['url'] as String? ?? '',
    server: j['server'] as String? ?? '',
    username: j['username'] as String? ?? '',
    password: j['password'] as String? ?? '',
    updatedAt: j['updatedAt'] as int?,
    channelCount: j['channelCount'] as int?,
  );
}

class Channel {
  const Channel(this.name, this.url, this.logo, this.group);

  final String name;
  final String url;
  final String logo;
  final String group;

  List<String> toRow() => [name, url, logo, group];

  static Channel fromRow(List<dynamic> r) =>
      Channel(r[0] as String, r[1] as String, r[2] as String, r[3] as String);
}

/// A fully prepared playlist: channels plus a group index, built once in a
/// background isolate so the UI never does heavy work.
class ChannelData {
  ChannelData(this.channels, this.groups, this.byGroup);

  final List<Channel> channels;

  /// Group names in playlist order.
  final List<String> groups;

  /// Group name -> indexes into [channels].
  final Map<String, List<int>> byGroup;

  static ChannelData build(List<Channel> channels) {
    final groups = <String>[];
    final byGroup = <String, List<int>>{};
    for (var i = 0; i < channels.length; i++) {
      final g = channels[i].group;
      final list = byGroup[g];
      if (list == null) {
        groups.add(g);
        byGroup[g] = [i];
      } else {
        list.add(i);
      }
    }
    return ChannelData(channels, groups, byGroup);
  }
}

enum ContentKind { live, movies, series }

extension ContentKindLabel on ContentKind {
  String get label => switch (this) {
    ContentKind.live => 'Live TV',
    ContentKind.movies => 'Movies',
    ContentKind.series => 'Series',
  };
}

/// Series rows store `series:<id>` as their URL; selecting one opens its
/// seasons instead of playing.
bool isSeriesRef(String url) => url.startsWith('series:');

class Season {
  Season(this.name, this.episodes);
  final String name;
  final List<Channel> episodes;
}
