import 'package:material_ui/material_ui.dart';

import '../data/store.dart';
import '../models.dart';
import 'focus_tile.dart';
import 'poster_grid.dart';
import 'player_screen.dart';
import 'series_screen.dart';
import 'theme.dart';

const _all = '\u0000all';
const _fav = '\u0000fav';
const _recent = '\u0000recent';

class ChannelsScreen extends StatefulWidget {
  const ChannelsScreen({super.key, required this.playlist, required this.kind});

  final Playlist playlist;
  final ContentKind kind;

  @override
  State<ChannelsScreen> createState() => _ChannelsScreenState();
}

class _ChannelsScreenState extends State<ChannelsScreen> {
  ChannelData? _data;
  Object? _error;
  String? _category; // null = no category chosen yet (phone layout)
  String _query = '';
  final _search = TextEditingController();
  late Set<String> _favs = Store.instance.favorites(widget.playlist.id);

  @override
  void initState() {
    super.initState();
    _load();
  }

  @override
  void dispose() {
    _search.dispose();
    super.dispose();
  }

  Future<void> _load({bool refresh = false}) async {
    setState(() => _error = null);
    try {
      final d = await Store.instance.load(widget.playlist, widget.kind, refresh: refresh);
      if (mounted) setState(() => _data = d);
    } catch (e) {
      if (mounted) setState(() => _error = e);
    }
  }

  String _label(String c) => switch (c) {
    _all => widget.kind == ContentKind.live ? 'All channels' : 'All ${widget.kind.label.toLowerCase()}',
    _fav => 'Favorites',
    _recent => 'Recently watched',
    _ => c,
  };

  int _count(String c) {
    final d = _data!;
    return switch (c) {
      _all => d.channels.length,
      _fav => _favs.length,
      _recent => Store.instance.recent(widget.playlist.id).length,
      _ => d.byGroup[c]?.length ?? 0,
    };
  }

  List<Channel> _channelsFor(String c) {
    final d = _data!;
    List<Channel> list;
    switch (c) {
      case _all:
        list = d.channels;
      case _fav:
        list = [
          for (final ch in d.channels)
            if (_favs.contains(ch.url)) ch,
        ];
      case _recent:
        final byUrl = {for (final ch in d.channels) ch.url: ch};
        list = [
          for (final u in Store.instance.recent(widget.playlist.id))
            if (byUrl[u] != null) byUrl[u]!,
        ];
      default:
        list = [for (final i in d.byGroup[c] ?? const <int>[]) d.channels[i]];
    }
    if (_query.isEmpty) return list;
    final q = _query.toLowerCase();
    return [
      for (final ch in list)
        if (ch.name.toLowerCase().contains(q)) ch,
    ];
  }

  Future<void> _play(List<Channel> list, int index) async {
    final ch = list[index];
    await Navigator.of(context).push(
      MaterialPageRoute(
        builder: (_) => isSeriesRef(ch.url)
            ? SeriesScreen(playlist: widget.playlist, series: ch)
            : PlayerScreen(
                playlistId: widget.playlist.id,
                channels: list,
                index: index,
                live: widget.kind == ContentKind.live,
              ),
      ),
    );
    if (mounted) setState(() => _favs = Store.instance.favorites(widget.playlist.id));
  }

  Future<void> _toggleFav(Channel ch) async {
    await Store.instance.toggleFavorite(widget.playlist.id, ch.url);
    setState(() => _favs = Store.instance.favorites(widget.playlist.id));
    if (mounted) {
      ScaffoldMessenger.of(context)
        ..hideCurrentSnackBar()
        ..showSnackBar(
          SnackBar(
            duration: const Duration(seconds: 1),
            content: Text(_favs.contains(ch.url) ? 'Added to favorites' : 'Removed from favorites'),
          ),
        );
    }
  }

  @override
  Widget build(BuildContext context) {
    final wide = MediaQuery.sizeOf(context).width >= 720;
    final d = _data;
    Widget body;
    if (_error != null) {
      body = Center(
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            const Icon(Icons.error_outline, size: 48, color: AppColors.textDim),
            const SizedBox(height: 12),
            Padding(
              padding: const EdgeInsets.symmetric(horizontal: 24),
              child: Text(
                'Could not load: ${_error.toString().replaceFirst('Exception: ', '')}',
                textAlign: TextAlign.center,
              ),
            ),
            const SizedBox(height: 16),
            FocusTile(autofocus: true, onTap: () => _load(refresh: true), child: const Text('Try again')),
          ],
        ),
      );
    } else if (d == null) {
      body = const Center(child: CircularProgressIndicator());
    } else if (wide) {
      final cat = _category ?? _all;
      body = Row(
        children: [
          SizedBox(width: 300, child: _categoryPane(d, cat, onPick: (c) => setState(() => _category = c))),
          Container(width: 1, color: AppColors.surfaceHigh),
          Expanded(child: _channelPane(cat)),
        ],
      );
    } else if (_category == null) {
      body = _categoryPane(d, null, onPick: (c) => setState(() => _category = c));
    } else {
      body = _channelPane(_category!);
    }

    return PopScope(
      canPop: wide || _category == null,
      onPopInvokedWithResult: (didPop, _) {
        if (!didPop) {
          setState(() {
            _category = null;
            _query = '';
            _search.clear();
          });
        }
      },
      child: Scaffold(
        appBar: AppBar(
          title: Text(!wide && _category != null ? _label(_category!) : widget.kind.label),
          actions: [
            IconButton(
              tooltip: 'Update playlist',
              icon: const Icon(Icons.refresh),
              onPressed: () async {
                setState(() => _data = null);
                await _load(refresh: true);
              },
            ),
          ],
        ),
        body: body,
      ),
    );
  }

  Widget _categoryPane(ChannelData d, String? selected, {required ValueChanged<String> onPick}) {
    final cats = [_all, _fav, _recent, ...d.groups];
    return ListView.builder(
      padding: const EdgeInsets.all(8),
      itemCount: cats.length,
      itemExtent: 52,
      itemBuilder: (_, i) {
        final c = cats[i];
        return Padding(
          padding: const EdgeInsets.symmetric(vertical: 2),
          child: FocusTile(
            autofocus: i == 0,
            selected: c == selected,
            onTap: () => onPick(c),
            // On TV, moving focus over a category previews it on the right.
            onFocus: selected != null ? () => onPick(c) : null,
            child: Row(
              children: [
                if (c == _fav)
                  const Padding(padding: EdgeInsets.only(right: 8), child: Icon(Icons.star, size: 18)),
                if (c == _recent)
                  const Padding(padding: EdgeInsets.only(right: 8), child: Icon(Icons.history, size: 18)),
                Expanded(child: Text(_label(c), maxLines: 1, overflow: TextOverflow.ellipsis)),
                Text('${_count(c)}', style: const TextStyle(fontSize: 12, color: AppColors.textDim)),
              ],
            ),
          ),
        );
      },
    );
  }

  Widget _channelPane(String cat) {
    final list = _channelsFor(cat);
    return Column(
      children: [
        Padding(
          padding: const EdgeInsets.fromLTRB(12, 10, 12, 6),
          child: TextField(
            controller: _search,
            onChanged: (v) => setState(() => _query = v.trim()),
            decoration: const InputDecoration(
              isDense: true,
              prefixIcon: Icon(Icons.search),
              hintText: 'Search channels',
            ),
          ),
        ),
        Expanded(
          child: list.isEmpty
              ? const Center(
                  child: Text('Nothing here', style: TextStyle(color: AppColors.textDim)),
                )
              : widget.kind != ContentKind.live
              ? PosterGrid(
                  key: PageStorageKey('grid-$cat'),
                  items: list,
                  favorites: _favs,
                  onTap: (i) => _play(list, i),
                  onLongPress: (i) => _toggleFav(list[i]),
                )
              : ListView.builder(
                  key: PageStorageKey('list-$cat'),
                  padding: const EdgeInsets.fromLTRB(8, 4, 8, 16),
                  itemCount: list.length,
                  itemExtent: 60, // fixed height = fast scrolling on huge lists
                  itemBuilder: (_, i) {
                    final ch = list[i];
                    return Padding(
                      padding: const EdgeInsets.symmetric(vertical: 2),
                      child: FocusTile(
                        onTap: () => _play(list, i),
                        onLongPress: () => _toggleFav(ch),
                        padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 6),
                        child: Row(
                          children: [
                            SizedBox(
                              width: 44,
                              child: Text(
                                '${i + 1}',
                                style: const TextStyle(fontSize: 12, color: AppColors.textDim),
                              ),
                            ),
                            ChannelLogo(url: ch.logo, name: ch.name),
                            const SizedBox(width: 12),
                            Expanded(child: Text(ch.name, maxLines: 1, overflow: TextOverflow.ellipsis)),
                            if (_favs.contains(ch.url))
                              const Icon(Icons.star, size: 18, color: AppColors.accent),
                          ],
                        ),
                      ),
                    );
                  },
                ),
        ),
      ],
    );
  }
}
