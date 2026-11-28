import 'package:material_ui/material_ui.dart';

import '../data/store.dart';
import '../main.dart';
import '../models.dart';
import 'add_playlist_screen.dart';
import 'dashboard_screen.dart';
import 'focus_tile.dart';
import 'theme.dart';

class HomeScreen extends StatefulWidget {
  const HomeScreen({super.key});

  @override
  State<HomeScreen> createState() => _HomeScreenState();
}

class _HomeScreenState extends State<HomeScreen> {
  List<Playlist> _playlists = Store.instance.playlists;

  void _reload() => setState(() => _playlists = Store.instance.playlists);

  Future<void> _add([Playlist? edit]) async {
    final changed = await Navigator.of(context)
        .push<bool>(MaterialPageRoute(builder: (_) => AddPlaylistScreen(edit: edit)));
    if (changed == true) _reload();
  }

  void _open(Playlist p) {
    Navigator.of(context)
        .push(MaterialPageRoute(builder: (_) => DashboardScreen(playlist: p)))
        .then((_) => _reload());
  }

  Future<void> _options(Playlist p) async {
    final action = await showModalBottomSheet<String>(
      context: context,
      backgroundColor: AppColors.surface,
      builder: (ctx) => SafeArea(
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            for (final (id, icon, label) in [
              ('refresh', Icons.refresh, 'Update playlist now'),
              ('edit', Icons.edit, 'Edit'),
              ('delete', Icons.delete_outline, 'Delete'),
            ])
              Padding(
                padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 2),
                child: FocusTile(
                  autofocus: id == 'refresh',
                  onTap: () => Navigator.pop(ctx, id),
                  padding: const EdgeInsets.all(14),
                  child: Row(children: [Icon(icon), const SizedBox(width: 16), Text(label)]),
                ),
              ),
            const SizedBox(height: 8),
          ],
        ),
      ),
    );
    if (!mounted || action == null) return;
    switch (action) {
      case 'refresh':
        final messenger = ScaffoldMessenger.of(context);
        messenger.showSnackBar(const SnackBar(content: Text('Updating…')));
        try {
          final d = await Store.instance.load(p, ContentKind.live, refresh: true);
          messenger.showSnackBar(SnackBar(content: Text('Updated: ${d.channels.length} channels')));
        } catch (e) {
          messenger.showSnackBar(SnackBar(content: Text('Update failed: $e')));
        }
        _reload();
      case 'edit':
        await _add(p);
      case 'delete':
        await Store.instance.deletePlaylist(p.id);
        _reload();
    }
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(
        title: const Row(
          children: [
            Icon(Icons.play_circle_fill, color: AppColors.accent, size: 30),
            SizedBox(width: 10),
            Text(appName),
          ],
        ),
      ),
      body: _playlists.isEmpty
          ? Center(
              child: Column(
                mainAxisSize: MainAxisSize.min,
                children: [
                  const Icon(Icons.live_tv, size: 72, color: AppColors.textDim),
                  const SizedBox(height: 16),
                  const Text('No playlists yet', style: TextStyle(fontSize: 18)),
                  const SizedBox(height: 6),
                  const Text(
                    'Add an M3U link or an Xtream Codes login to start.',
                    style: TextStyle(color: AppColors.textDim),
                  ),
                  const SizedBox(height: 24),
                  FocusTile(
                    autofocus: true,
                    onTap: _add,
                    padding: const EdgeInsets.symmetric(horizontal: 24, vertical: 14),
                    child: const Row(
                      mainAxisSize: MainAxisSize.min,
                      children: [
                        Icon(Icons.add),
                        SizedBox(width: 8),
                        Text('Add playlist', style: TextStyle(fontWeight: FontWeight.w600)),
                      ],
                    ),
                  ),
                ],
              ),
            )
          : ListView(
              padding: const EdgeInsets.all(16),
              children: [
                for (final (i, p) in _playlists.indexed)
                  Padding(
                    padding: const EdgeInsets.only(bottom: 10),
                    child: Container(
                      decoration: BoxDecoration(
                        color: AppColors.surface,
                        borderRadius: BorderRadius.circular(14),
                      ),
                      child: FocusTile(
                        autofocus: i == 0,
                        radius: 14,
                        padding: const EdgeInsets.all(16),
                        onTap: () => _open(p),
                        onLongPress: () => _options(p),
                        child: Row(
                          children: [
                            Icon(p.type == PlaylistType.xtream ? Icons.dns : Icons.playlist_play, size: 32),
                            const SizedBox(width: 16),
                            Expanded(
                              child: Column(
                                crossAxisAlignment: CrossAxisAlignment.start,
                                children: [
                                  Text(
                                    p.name,
                                    style: const TextStyle(fontSize: 17, fontWeight: FontWeight.w600),
                                  ),
                                  const SizedBox(height: 4),
                                  Text(
                                    _subtitle(p),
                                    style: const TextStyle(color: AppColors.textDim, fontSize: 13),
                                  ),
                                ],
                              ),
                            ),
                            IconButton(
                              tooltip: 'Options',
                              icon: const Icon(Icons.more_vert),
                              onPressed: () => _options(p),
                            ),
                          ],
                        ),
                      ),
                    ),
                  ),
                const SizedBox(height: 6),
                FocusTile(
                  onTap: _add,
                  padding: const EdgeInsets.all(16),
                  child: const Row(children: [Icon(Icons.add), SizedBox(width: 12), Text('Add playlist')]),
                ),
                const SizedBox(height: 12),
                const Text(
                  'Tip: long-press a playlist (or press Menu on a remote) for options.',
                  style: TextStyle(color: AppColors.textDim, fontSize: 12),
                ),
              ],
            ),
    );
  }

  String _subtitle(Playlist p) {
    final kind = p.type == PlaylistType.xtream ? 'Xtream' : 'M3U';
    final count = p.channelCount == null ? 'not loaded yet' : '${p.channelCount} channels';
    return '$kind · $count';
  }
}
