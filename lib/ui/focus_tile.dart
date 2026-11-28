import 'package:cached_network_image/cached_network_image.dart';
import 'package:flutter/services.dart';
import 'package:material_ui/material_ui.dart';

import 'theme.dart';

/// A tile that works the same with touch and with a TV remote / D-pad:
/// it highlights when focused and activates on OK / Enter.
class FocusTile extends StatefulWidget {
  const FocusTile({
    super.key,
    required this.child,
    required this.onTap,
    this.onLongPress,
    this.onFocus,
    this.onFocusChange,
    this.selected = false,
    this.autofocus = false,
    this.focusNode,
    this.radius = 12,
    this.padding = const EdgeInsets.symmetric(horizontal: 14, vertical: 8),
  });

  final Widget child;
  final VoidCallback onTap;
  final VoidCallback? onLongPress;
  final VoidCallback? onFocus;
  final ValueChanged<bool>? onFocusChange;
  final bool selected;
  final bool autofocus;
  final FocusNode? focusNode;
  final double radius;
  final EdgeInsets padding;

  @override
  State<FocusTile> createState() => _FocusTileState();
}

class _FocusTileState extends State<FocusTile> {
  bool _focused = false;

  KeyEventResult _onKey(FocusNode node, KeyEvent e) {
    if (e is! KeyDownEvent) return KeyEventResult.ignored;
    final k = e.logicalKey;
    if (k == LogicalKeyboardKey.select ||
        k == LogicalKeyboardKey.enter ||
        k == LogicalKeyboardKey.numpadEnter ||
        k == LogicalKeyboardKey.gameButtonA) {
      widget.onTap();
      return KeyEventResult.handled;
    }
    if (k == LogicalKeyboardKey.contextMenu && widget.onLongPress != null) {
      widget.onLongPress!();
      return KeyEventResult.handled;
    }
    return KeyEventResult.ignored;
  }

  @override
  Widget build(BuildContext context) {
    final bg = _focused
        ? AppColors.accent
        : widget.selected
        ? AppColors.accentSoft
        : Colors.transparent;
    return Focus(
      focusNode: widget.focusNode,
      autofocus: widget.autofocus,
      onKeyEvent: _onKey,
      onFocusChange: (f) {
        setState(() => _focused = f);
        if (f) widget.onFocus?.call();
        widget.onFocusChange?.call(f);
      },
      child: GestureDetector(
        behavior: HitTestBehavior.opaque,
        onTap: widget.onTap,
        onLongPress: widget.onLongPress,
        child: AnimatedContainer(
          duration: const Duration(milliseconds: 90),
          padding: widget.padding,
          decoration: BoxDecoration(color: bg, borderRadius: BorderRadius.circular(widget.radius)),
          child: DefaultTextStyle.merge(
            style: TextStyle(color: _focused ? Colors.white : AppColors.text),
            child: IconTheme.merge(
              data: IconThemeData(color: _focused ? Colors.white : AppColors.textDim),
              child: widget.child,
            ),
          ),
        ),
      ),
    );
  }
}

/// Small channel logo with a lettered fallback. Images are cached on disk.
class ChannelLogo extends StatelessWidget {
  const ChannelLogo({super.key, required this.url, required this.name, this.size = 40});

  final String url;
  final String name;
  final double size;

  @override
  Widget build(BuildContext context) {
    final fallback = Container(
      width: size,
      height: size,
      alignment: Alignment.center,
      decoration: BoxDecoration(color: AppColors.surfaceHigh, borderRadius: BorderRadius.circular(8)),
      child: Text(
        name.isEmpty ? '?' : name.characters.first.toUpperCase(),
        style: const TextStyle(fontWeight: FontWeight.w700, color: AppColors.textDim),
      ),
    );
    if (url.isEmpty || !url.startsWith('http')) return fallback;
    final dpr = MediaQuery.devicePixelRatioOf(context);
    return ClipRRect(
      borderRadius: BorderRadius.circular(8),
      child: SizedBox(
        width: size,
        height: size,
        child: CachedLogo(url: url, cacheSize: (size * dpr).round(), fallback: fallback),
      ),
    );
  }
}

class CachedLogo extends StatelessWidget {
  const CachedLogo({super.key, required this.url, required this.cacheSize, required this.fallback});

  final String url;
  final int cacheSize;
  final Widget fallback;

  @override
  Widget build(BuildContext context) => CachedNetworkImage(
    imageUrl: url,
    memCacheWidth: cacheSize,
    fit: BoxFit.contain,
    fadeInDuration: const Duration(milliseconds: 120),
    placeholder: (_, _) => fallback,
    errorWidget: (_, _, _) => fallback,
  );
}
