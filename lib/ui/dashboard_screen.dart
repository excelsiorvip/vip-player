import 'dart:async';

import 'package:material_ui/material_ui.dart';

import '../data/store.dart';
import '../main.dart';
import '../models.dart';
import 'channels_screen.dart';
import 'focus_tile.dart';
import 'theme.dart';

/// Playlist home: three big section tiles (Live TV, Movies, Series).
class DashboardScreen extends StatefulWidget {
  const DashboardScreen({super.key, required this.playlist});

  final Playlist playlist;

  @override
  State<DashboardScreen> createState() => _DashboardScreenState();
}

class _DashboardScreenState extends State<DashboardScreen> {
  late Timer _clock;
  DateTime _now = DateTime.now();

  @override
  void initState() {
    super.initState();
    _clock = Timer.periodic(const Duration(seconds: 20), (_) => setState(() => _now = DateTime.now()));
  }

  @override
  void dispose() {
    _clock.cancel();
    super.dispose();
  }

  void _open(ContentKind kind) {
    Navigator.of(context)
        .push(
          MaterialPageRoute(
            builder: (_) => ChannelsScreen(playlist: widget.playlist, kind: kind),
          ),
        )
        .then((_) => setState(() {}));
  }

  @override
  Widget build(BuildContext context) {
    final p = widget.playlist;
    final wide = MediaQuery.sizeOf(context).width >= 720;
    final tiles = [
      (ContentKind.live, Icons.live_tv_rounded, const [Color(0xFFFF6A3D), Color(0xFFE0423A)]),
      (ContentKind.movies, Icons.movie_rounded, const [Color(0xFF3D8BFF), Color(0xFF2B5FD9)]),
      (ContentKind.series, Icons.video_library_rounded, const [Color(0xFF9B5CFF), Color(0xFF6B3BD9)]),
    ];
    final hh = _now.hour.toString().padLeft(2, '0');
    final mm = _now.minute.toString().padLeft(2, '0');
    return Scaffold(
      body: SafeArea(
        child: Padding(
          padding: const EdgeInsets.all(24),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Row(
                children: [
                  const Icon(Icons.play_circle_fill, color: AppColors.accent, size: 34),
                  const SizedBox(width: 10),
                  Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      const Text(appName, style: TextStyle(fontSize: 20, fontWeight: FontWeight.w800)),
                      Text(p.name, style: const TextStyle(color: AppColors.textDim)),
                    ],
                  ),
                  const Spacer(),
                  Text('$hh:$mm', style: const TextStyle(fontSize: 26, fontWeight: FontWeight.w300)),
                ],
              ),
              const SizedBox(height: 24),
              Expanded(
                child: Flex(
                  direction: wide ? Axis.horizontal : Axis.vertical,
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: [
                    for (final (i, (kind, icon, colors)) in tiles.indexed)
                      Expanded(
                        child: Padding(
                          padding: const EdgeInsets.all(8),
                          child: _SectionTile(
                            autofocus: i == 0,
                            icon: icon,
                            label: kind.label,
                            count: Store.instance.cachedCount(p.id, kind),
                            colors: colors,
                            onTap: () => _open(kind),
                          ),
                        ),
                      ),
                  ],
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }
}

class _SectionTile extends StatefulWidget {
  const _SectionTile({
    required this.icon,
    required this.label,
    required this.colors,
    required this.onTap,
    this.count,
    this.autofocus = false,
  });

  final IconData icon;
  final String label;
  final List<Color> colors;
  final VoidCallback onTap;
  final int? count;
  final bool autofocus;

  @override
  State<_SectionTile> createState() => _SectionTileState();
}

class _SectionTileState extends State<_SectionTile> {
  bool _focused = false;

  @override
  Widget build(BuildContext context) {
    return FocusTile(
      autofocus: widget.autofocus,
      radius: 22,
      padding: EdgeInsets.zero,
      onTap: widget.onTap,
      onFocusChange: (f) => setState(() => _focused = f),
      child: AnimatedScale(
        scale: _focused ? 1.04 : 1,
        duration: const Duration(milliseconds: 120),
        child: Container(
          decoration: BoxDecoration(
            borderRadius: BorderRadius.circular(22),
            border: _focused ? Border.all(color: Colors.white, width: 3) : null,
            gradient: LinearGradient(
              begin: Alignment.topLeft,
              end: Alignment.bottomRight,
              colors: widget.colors,
            ),
          ),
          child: Center(
            child: Column(
              mainAxisSize: MainAxisSize.min,
              children: [
                Icon(widget.icon, size: 64, color: Colors.white),
                const SizedBox(height: 12),
                Text(
                  widget.label,
                  style: const TextStyle(fontSize: 22, fontWeight: FontWeight.w800, color: Colors.white),
                ),
                if (widget.count != null)
                  Text('${widget.count}', style: const TextStyle(color: Colors.white70)),
              ],
            ),
          ),
        ),
      ),
    );
  }
}
