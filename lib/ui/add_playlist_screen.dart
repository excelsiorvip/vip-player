import 'package:material_ui/material_ui.dart';

import '../data/store.dart';
import '../data/xtream.dart';
import '../models.dart';
import 'focus_tile.dart';
import 'theme.dart';

class AddPlaylistScreen extends StatefulWidget {
  const AddPlaylistScreen({super.key, this.edit});

  final Playlist? edit;

  @override
  State<AddPlaylistScreen> createState() => _AddPlaylistScreenState();
}

class _AddPlaylistScreenState extends State<AddPlaylistScreen> {
  late PlaylistType _type = widget.edit?.type ?? PlaylistType.xtream;
  late final _name = TextEditingController(text: widget.edit?.name ?? '');
  late final _url = TextEditingController(text: widget.edit?.url ?? '');
  late final _server = TextEditingController(text: widget.edit?.server ?? '');
  late final _user = TextEditingController(text: widget.edit?.username ?? '');
  late final _pass = TextEditingController(text: widget.edit?.password ?? '');
  bool _busy = false;
  String? _error;

  @override
  void dispose() {
    for (final c in [_name, _url, _server, _user, _pass]) {
      c.dispose();
    }
    super.dispose();
  }

  Future<void> _save() async {
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      final isX = _type == PlaylistType.xtream;
      if (isX) {
        if (_server.text.trim().isEmpty || _user.text.trim().isEmpty) {
          throw Exception('Enter the server, username and password');
        }
        await XtreamClient(_server.text, _user.text.trim(), _pass.text.trim()).login();
      } else if (!_url.text.trim().startsWith('http')) {
        throw Exception('Enter a valid http(s) playlist link');
      }
      final p =
          widget.edit ??
          Playlist(id: DateTime.now().microsecondsSinceEpoch.toString(), name: '', type: _type);
      p
        ..name = _name.text.trim().isEmpty ? (isX ? 'My TV' : 'My playlist') : _name.text.trim()
        ..url = _url.text.trim()
        ..server = isX ? XtreamClient.normalizeServer(_server.text) : ''
        ..username = _user.text.trim()
        ..password = _pass.text.trim();
      // Download + parse + cache right away so the first open is instant.
      await Store.instance.load(p, ContentKind.live, refresh: true);
      // Warm the Movies and Series caches in the background.
      if (isX) {
        for (final k in [ContentKind.movies, ContentKind.series]) {
          Store.instance.load(p, k, refresh: true).ignore();
        }
      }
      if (mounted) Navigator.pop(context, true);
    } catch (e) {
      setState(() => _error = e.toString().replaceFirst('Exception: ', ''));
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Widget _field(
    TextEditingController c,
    String label, {
    bool obscure = false,
    TextInputType? keyboard,
    String? hint,
  }) => Padding(
    padding: const EdgeInsets.only(bottom: 12),
    child: TextField(
      controller: c,
      obscureText: obscure,
      keyboardType: keyboard,
      autocorrect: false,
      textInputAction: TextInputAction.next,
      decoration: InputDecoration(labelText: label, hintText: hint),
    ),
  );

  @override
  Widget build(BuildContext context) {
    final isX = _type == PlaylistType.xtream;
    return Scaffold(
      appBar: AppBar(title: Text(widget.edit == null ? 'Add playlist' : 'Edit playlist')),
      body: Center(
        child: ConstrainedBox(
          constraints: const BoxConstraints(maxWidth: 560),
          child: ListView(
            padding: const EdgeInsets.all(20),
            children: [
              if (widget.edit == null)
                Row(
                  children: [
                    for (final (t, label) in [
                      (PlaylistType.xtream, 'Xtream Codes login'),
                      (PlaylistType.m3u, 'M3U link'),
                    ])
                      Expanded(
                        child: Padding(
                          padding: const EdgeInsets.only(right: 8),
                          child: FocusTile(
                            autofocus: t == PlaylistType.xtream,
                            selected: _type == t,
                            onTap: () => setState(() => _type = t),
                            padding: const EdgeInsets.all(14),
                            child: Center(
                              child: Text(label, style: const TextStyle(fontWeight: FontWeight.w600)),
                            ),
                          ),
                        ),
                      ),
                  ],
                ),
              const SizedBox(height: 20),
              _field(_name, 'Name (optional)'),
              if (isX) ...[
                _field(_server, 'Server URL', keyboard: TextInputType.url, hint: 'http://example.com:8080'),
                _field(_user, 'Username'),
                _field(_pass, 'Password', obscure: true),
              ] else
                _field(
                  _url,
                  'Playlist link (M3U)',
                  keyboard: TextInputType.url,
                  hint: 'http://…/playlist.m3u',
                ),
              if (_error != null)
                Padding(
                  padding: const EdgeInsets.only(bottom: 12),
                  child: Text(_error!, style: const TextStyle(color: Color(0xFFFF8A80))),
                ),
              const SizedBox(height: 8),
              Container(
                decoration: BoxDecoration(
                  color: AppColors.surfaceHigh,
                  borderRadius: BorderRadius.circular(12),
                ),
                child: FocusTile(
                  onTap: _busy ? () {} : _save,
                  padding: const EdgeInsets.all(16),
                  child: Center(
                    child: _busy
                        ? const Row(
                            mainAxisSize: MainAxisSize.min,
                            children: [
                              SizedBox(
                                width: 18,
                                height: 18,
                                child: CircularProgressIndicator(strokeWidth: 2),
                              ),
                              SizedBox(width: 12),
                              Text('Loading channels…'),
                            ],
                          )
                        : const Text('Save and load', style: TextStyle(fontWeight: FontWeight.w700)),
                  ),
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }
}
