import 'dart:async';

import 'package:flutter/services.dart';
import 'package:material_ui/material_ui.dart';
import 'package:media_kit/media_kit.dart';
import 'package:media_kit_video/media_kit_video.dart';

import '../data/store.dart';
import '../models.dart';
import 'focus_tile.dart';
import 'theme.dart';

/// Full screen live player.
///
/// Remote: Up/Down or Channel +/- = zap, OK = show info, Left/Right = show
/// info, Menu = audio/subtitle tracks, Back = return to the list.
class PlayerScreen extends StatefulWidget {
  const PlayerScreen({
    super.key,
    required this.playlistId,
    required this.channels,
    required this.index,
    this.live = true,
  });

  final String playlistId;
  final List<Channel> channels;
  final int index;

  /// Live channels reconnect when they end; movies and episodes can seek.
  final bool live;

  @override
  State<PlayerScreen> createState() => _PlayerScreenState();
}

class _PlayerScreenState extends State<PlayerScreen> {
  late final Player _player = Player(
    configuration: const PlayerConfiguration(bufferSize: 32 * 1024 * 1024, title: 'VIP Player'),
  );
  late final VideoController _video = VideoController(_player);
  final _focus = FocusNode();
  final List<StreamSubscription<dynamic>> _subs = [];

  late int _index = widget.index;
  bool _buffering = true;
  bool _overlay = true;
  String? _status;
  int _retries = 0;
  Timer? _hideTimer;
  Timer? _retryTimer;
  Timer? _stallTimer;
  BoxFit _fit = BoxFit.contain;
  Duration? _resumeAt;

  Channel get _channel => widget.channels[_index];

  @override
  void initState() {
    super.initState();
    SystemChrome.setEnabledSystemUIMode(SystemUiMode.immersiveSticky);
    _configure();
    _subs
      ..add(
        _player.stream.buffering.listen((b) {
          if (!mounted) return;
          setState(() => _buffering = b);
          _stallTimer?.cancel();
          // Live streams sometimes stall forever: reopen after 15 s of buffering.
          if (b) _stallTimer = Timer(const Duration(seconds: 15), () => _reconnect('Stream stalled'));
        }),
      )
      ..add(
        _player.stream.playing.listen((p) {
          if (p && mounted) {
            setState(() {
              _retries = 0;
              _status = null;
            });
          }
        }),
      )
      ..add(_player.stream.error.listen((e) => _reconnect('Stream error')))
      // A live stream should never "complete": if it does, the connection dropped.
      ..add(
        _player.stream.completed.listen((done) {
          if (!done) return;
          if (widget.live) {
            _reconnect('Connection lost');
          } else if (mounted) {
            setState(() => _status = 'Finished');
            _showOverlay();
          }
        }),
      );
    _open();
  }

  Future<void> _configure() async {
    final p = _player.platform;
    if (p is NativePlayer) {
      await p.setProperty('network-timeout', '20');
      await p.setProperty('user-agent', 'VIPPlayer/1.0');
      await p.setProperty(
        'demuxer-lavf-o',
        'reconnect=1,reconnect_streamed=1,reconnect_on_network_error=1,reconnect_delay_max=4',
      );
      await p.setProperty('cache', 'yes');
      await p.setProperty('demuxer-readahead-secs', '10');
    }
  }

  Future<void> _open() async {
    _retryTimer?.cancel();
    _stallTimer?.cancel();
    setState(() => _buffering = true);
    _showOverlay();
    final resume = _resumeAt;
    _resumeAt = null;
    await _player.open(Media(_channel.url));
    if (resume != null && resume > Duration.zero) {
      await _player.stream.duration
          .firstWhere((d) => d > Duration.zero)
          .timeout(const Duration(seconds: 20), onTimeout: () => Duration.zero);
      await _player.seek(resume);
    }
    Store.instance.addRecent(widget.playlistId, _channel.url);
  }

  void _reconnect(String why) {
    if (!mounted || (_retryTimer?.isActive ?? false)) return;
    _retries++;
    if (_retries > 8) {
      setState(() => _status = '$why. The channel may be offline.');
      return;
    }
    if (!widget.live) _resumeAt = _player.state.position;
    final delay = Duration(seconds: _retries < 3 ? 1 : 3);
    setState(() => _status = '$why, reconnecting ($_retries)…');
    _retryTimer = Timer(delay, () {
      if (mounted) _open();
    });
  }

  void _zap(int delta) {
    final n = widget.channels.length;
    _index = (_index + delta + n) % n;
    _resumeAt = null;
    _retries = 0;
    _status = null;
    _open();
  }

  void _showOverlay() {
    setState(() => _overlay = true);
    _hideTimer?.cancel();
    _hideTimer = Timer(const Duration(seconds: 4), () {
      if (mounted) setState(() => _overlay = false);
    });
  }

  void _cycleFit() {
    const fits = [BoxFit.contain, BoxFit.cover, BoxFit.fill];
    setState(() => _fit = fits[(fits.indexOf(_fit) + 1) % fits.length]);
    _showOverlay();
  }

  Future<void> _tracks() async {
    _hideTimer?.cancel();
    final tracks = _player.state.tracks;
    final current = _player.state.track;
    String audioLabel(AudioTrack t) => switch (t.id) {
      'auto' => 'Automatic',
      'no' => 'Off',
      _ => [
        t.title,
        t.language,
      ].whereType<String>().where((s) => s.isNotEmpty).join(' · ').ifEmpty('Track ${t.id}'),
    };
    String subLabel(SubtitleTrack t) => switch (t.id) {
      'auto' => 'Automatic',
      'no' => 'Off',
      _ => [
        t.title,
        t.language,
      ].whereType<String>().where((s) => s.isNotEmpty).join(' · ').ifEmpty('Track ${t.id}'),
    };
    await showDialog<void>(
      context: context,
      builder: (ctx) => Dialog(
        backgroundColor: AppColors.surface,
        child: ConstrainedBox(
          constraints: const BoxConstraints(maxWidth: 420, maxHeight: 520),
          child: ListView(
            padding: const EdgeInsets.all(16),
            shrinkWrap: true,
            children: [
              const Text(
                'Audio',
                style: TextStyle(fontWeight: FontWeight.w700, color: AppColors.textDim),
              ),
              for (final (i, t) in tracks.audio.indexed)
                FocusTile(
                  autofocus: i == 0,
                  selected: t == current.audio,
                  onTap: () {
                    _player.setAudioTrack(t);
                    Navigator.pop(ctx);
                  },
                  child: Text(audioLabel(t)),
                ),
              const SizedBox(height: 12),
              const Text(
                'Subtitles',
                style: TextStyle(fontWeight: FontWeight.w700, color: AppColors.textDim),
              ),
              for (final t in tracks.subtitle)
                FocusTile(
                  selected: t == current.subtitle,
                  onTap: () {
                    _player.setSubtitleTrack(t);
                    Navigator.pop(ctx);
                  },
                  child: Text(subLabel(t)),
                ),
            ],
          ),
        ),
      ),
    );
    _focus.requestFocus();
    _showOverlay();
  }

  KeyEventResult _onKey(FocusNode node, KeyEvent e) {
    if (e is! KeyDownEvent && e is! KeyRepeatEvent) return KeyEventResult.ignored;
    final k = e.logicalKey;
    if (k == LogicalKeyboardKey.arrowUp ||
        k == LogicalKeyboardKey.channelUp ||
        k == LogicalKeyboardKey.pageUp) {
      _zap(-1);
    } else if (k == LogicalKeyboardKey.arrowDown ||
        k == LogicalKeyboardKey.channelDown ||
        k == LogicalKeyboardKey.pageDown) {
      _zap(1);
    } else if (k == LogicalKeyboardKey.contextMenu || k == LogicalKeyboardKey.keyT) {
      _tracks();
    } else if (k == LogicalKeyboardKey.keyF || k == LogicalKeyboardKey.info) {
      _cycleFit();
    } else if (!widget.live && (k == LogicalKeyboardKey.arrowLeft || k == LogicalKeyboardKey.mediaRewind)) {
      _seekBy(-10);
    } else if (!widget.live &&
        (k == LogicalKeyboardKey.arrowRight || k == LogicalKeyboardKey.mediaFastForward)) {
      _seekBy(10);
    } else if (!widget.live && (k == LogicalKeyboardKey.select || k == LogicalKeyboardKey.enter)) {
      _player.playOrPause();
      _showOverlay();
    } else if (k == LogicalKeyboardKey.select ||
        k == LogicalKeyboardKey.enter ||
        k == LogicalKeyboardKey.arrowLeft ||
        k == LogicalKeyboardKey.arrowRight) {
      _showOverlay();
    } else if (k == LogicalKeyboardKey.mediaPlayPause || k == LogicalKeyboardKey.space) {
      _player.playOrPause();
    } else {
      return KeyEventResult.ignored;
    }
    return KeyEventResult.handled;
  }

  @override
  void dispose() {
    for (final s in _subs) {
      s.cancel();
    }
    _hideTimer?.cancel();
    _retryTimer?.cancel();
    _stallTimer?.cancel();
    _player.dispose();
    _focus.dispose();
    SystemChrome.setEnabledSystemUIMode(SystemUiMode.edgeToEdge);
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      backgroundColor: Colors.black,
      body: Focus(
        focusNode: _focus,
        autofocus: true,
        onKeyEvent: _onKey,
        child: GestureDetector(
          behavior: HitTestBehavior.opaque,
          onTap: () => _overlay ? setState(() => _overlay = false) : _showOverlay(),
          onVerticalDragEnd: (d) {
            final v = d.primaryVelocity ?? 0;
            if (v.abs() > 300) _zap(v < 0 ? 1 : -1);
          },
          child: Stack(
            fit: StackFit.expand,
            children: [
              Video(controller: _video, controls: NoVideoControls, fit: _fit),
              if (_buffering || _status != null)
                Center(
                  child: Column(
                    mainAxisSize: MainAxisSize.min,
                    children: [
                      if (_buffering) const CircularProgressIndicator(color: AppColors.accent),
                      if (_status != null)
                        Padding(
                          padding: const EdgeInsets.only(top: 14),
                          child: Text(_status!, style: const TextStyle(color: Colors.white70)),
                        ),
                    ],
                  ),
                ),
              AnimatedOpacity(
                opacity: _overlay ? 1 : 0,
                duration: const Duration(milliseconds: 200),
                child: IgnorePointer(ignoring: !_overlay, child: _infoBar()),
              ),
            ],
          ),
        ),
      ),
    );
  }

  void _seekBy(int seconds) {
    final st = _player.state;
    var t = st.position + Duration(seconds: seconds);
    if (t < Duration.zero) t = Duration.zero;
    if (st.duration > Duration.zero && t > st.duration) t = st.duration;
    _player.seek(t);
    _showOverlay();
  }

  static String _fmt(Duration d) {
    final h = d.inHours, m = d.inMinutes % 60, s = d.inSeconds % 60;
    String two(int v) => v.toString().padLeft(2, '0');
    return h > 0 ? '$h:${two(m)}:${two(s)}' : '${two(m)}:${two(s)}';
  }

  Widget _progress() => StreamBuilder<Duration>(
    stream: _player.stream.position,
    builder: (_, snap) {
      final pos = snap.data ?? _player.state.position;
      final dur = _player.state.duration;
      final v = dur.inMilliseconds > 0 ? (pos.inMilliseconds / dur.inMilliseconds).clamp(0.0, 1.0) : 0.0;
      return Padding(
        padding: const EdgeInsets.only(top: 8),
        child: Row(
          children: [
            Text(_fmt(pos), style: const TextStyle(color: Colors.white70, fontSize: 12)),
            const SizedBox(width: 8),
            Expanded(
              child: ClipRRect(
                borderRadius: BorderRadius.circular(3),
                child: LinearProgressIndicator(
                  value: v,
                  minHeight: 5,
                  color: AppColors.accent,
                  backgroundColor: Colors.white24,
                ),
              ),
            ),
            const SizedBox(width: 8),
            Text(_fmt(dur), style: const TextStyle(color: Colors.white70, fontSize: 12)),
          ],
        ),
      );
    },
  );

  Widget _infoBar() {
    return Align(
      alignment: Alignment.bottomCenter,
      child: Container(
        padding: const EdgeInsets.fromLTRB(24, 40, 24, 20),
        decoration: const BoxDecoration(
          gradient: LinearGradient(
            begin: Alignment.topCenter,
            end: Alignment.bottomCenter,
            colors: [Colors.transparent, Color(0xDD000000)],
          ),
        ),
        child: Row(
          children: [
            ChannelLogo(url: _channel.logo, name: _channel.name, size: 56),
            const SizedBox(width: 16),
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                mainAxisSize: MainAxisSize.min,
                children: [
                  Text(
                    '${_index + 1}  ${_channel.name}',
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    style: const TextStyle(fontSize: 20, fontWeight: FontWeight.w700, color: Colors.white),
                  ),
                  const SizedBox(height: 4),
                  Text(_channel.group, style: const TextStyle(color: Colors.white60)),
                  if (!widget.live) _progress(),
                ],
              ),
            ),
            _btn(Icons.keyboard_arrow_up, 'Previous', () => _zap(-1)),
            _btn(Icons.keyboard_arrow_down, 'Next', () => _zap(1)),
            if (!widget.live) ...[
              _btn(Icons.replay_10, 'Back 10 s', () => _seekBy(-10)),
              _btn(Icons.forward_10, 'Forward 10 s', () => _seekBy(10)),
            ],
            _btn(Icons.aspect_ratio, 'Picture size', _cycleFit),
            _btn(Icons.subtitles_outlined, 'Audio and subtitles', _tracks),
          ],
        ),
      ),
    );
  }

  Widget _btn(IconData icon, String tip, VoidCallback onTap) => ExcludeFocus(
    child: IconButton(tooltip: tip, color: Colors.white, iconSize: 28, icon: Icon(icon), onPressed: onTap),
  );
}

extension on String {
  String ifEmpty(String other) => isEmpty ? other : this;
}
