import 'package:material_ui/material_ui.dart';

import '../data/store.dart';
import '../models.dart';
import 'focus_tile.dart';
import 'player_screen.dart';
import 'theme.dart';

/// Seasons on top, episodes below. Selecting an episode plays it; Up/Down in
/// the player moves to the previous / next episode.
class SeriesScreen extends StatefulWidget {
  const SeriesScreen({super.key, required this.playlist, required this.series});

  final Playlist playlist;
  final Channel series;

  @override
  State<SeriesScreen> createState() => _SeriesScreenState();
}

class _SeriesScreenState extends State<SeriesScreen> {
  List<Season>? _seasons;
  Object? _error;
  int _season = 0;

  @override
  void initState() {
    super.initState();
    _load();
  }

  Future<void> _load() async {
    try {
      final s = await Store.instance.seasons(widget.playlist, widget.series.url);
      if (mounted) setState(() => _seasons = s);
    } catch (e) {
      if (mounted) setState(() => _error = e);
    }
  }

  @override
  Widget build(BuildContext context) {
    final seasons = _seasons;
    Widget body;
    if (_error != null) {
      body = Center(child: Text('Could not load episodes: $_error'));
    } else if (seasons == null) {
      body = const Center(child: CircularProgressIndicator());
    } else if (seasons.isEmpty) {
      body = const Center(
        child: Text('No episodes', style: TextStyle(color: AppColors.textDim)),
      );
    } else {
      final eps = seasons[_season].episodes;
      body = Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          SizedBox(
            height: 56,
            child: ListView.builder(
              scrollDirection: Axis.horizontal,
              padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 6),
              itemCount: seasons.length,
              itemBuilder: (_, i) => Padding(
                padding: const EdgeInsets.only(right: 6),
                child: FocusTile(
                  autofocus: i == 0,
                  selected: i == _season,
                  onTap: () => setState(() => _season = i),
                  onFocus: () => setState(() => _season = i),
                  child: Center(child: Text(seasons[i].name)),
                ),
              ),
            ),
          ),
          Expanded(
            child: ListView.builder(
              padding: const EdgeInsets.all(8),
              itemCount: eps.length,
              itemExtent: 68,
              itemBuilder: (_, i) => Padding(
                padding: const EdgeInsets.symmetric(vertical: 2),
                child: FocusTile(
                  onTap: () => Navigator.of(context).push(
                    MaterialPageRoute(
                      builder: (_) =>
                          PlayerScreen(playlistId: widget.playlist.id, channels: eps, index: i, live: false),
                    ),
                  ),
                  child: Row(
                    children: [
                      ChannelLogo(url: eps[i].logo, name: eps[i].name, size: 52),
                      const SizedBox(width: 12),
                      Expanded(child: Text(eps[i].name, maxLines: 2, overflow: TextOverflow.ellipsis)),
                      const Icon(Icons.play_arrow),
                    ],
                  ),
                ),
              ),
            ),
          ),
        ],
      );
    }
    return Scaffold(
      appBar: AppBar(title: Text(widget.series.name)),
      body: body,
    );
  }
}
