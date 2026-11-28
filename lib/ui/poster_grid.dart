import 'package:cached_network_image/cached_network_image.dart';
import 'package:material_ui/material_ui.dart';

import '../models.dart';
import 'focus_tile.dart';
import 'theme.dart';

/// Lazy grid of posters for movies and series.
class PosterGrid extends StatelessWidget {
  const PosterGrid({
    super.key,
    required this.items,
    required this.onTap,
    this.onLongPress,
    this.favorites = const {},
  });

  final List<Channel> items;
  final ValueChanged<int> onTap;
  final ValueChanged<int>? onLongPress;
  final Set<String> favorites;

  @override
  Widget build(BuildContext context) {
    final dpr = MediaQuery.devicePixelRatioOf(context);
    return GridView.builder(
      padding: const EdgeInsets.fromLTRB(10, 4, 10, 16),
      gridDelegate: const SliverGridDelegateWithMaxCrossAxisExtent(
        maxCrossAxisExtent: 150,
        childAspectRatio: 0.56,
        mainAxisSpacing: 6,
        crossAxisSpacing: 6,
      ),
      itemCount: items.length,
      itemBuilder: (_, i) {
        final it = items[i];
        final placeholder = Container(
          color: AppColors.surfaceHigh,
          alignment: Alignment.center,
          padding: const EdgeInsets.all(8),
          child: Text(
            it.name,
            textAlign: TextAlign.center,
            maxLines: 4,
            overflow: TextOverflow.ellipsis,
            style: const TextStyle(color: AppColors.textDim, fontSize: 12),
          ),
        );
        return FocusTile(
          padding: const EdgeInsets.all(4),
          onTap: () => onTap(i),
          onLongPress: onLongPress == null ? null : () => onLongPress!(i),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              Expanded(
                child: ClipRRect(
                  borderRadius: BorderRadius.circular(8),
                  child: Stack(
                    fit: StackFit.expand,
                    children: [
                      it.logo.startsWith('http')
                          ? CachedNetworkImage(
                              imageUrl: it.logo,
                              memCacheWidth: (150 * dpr).round(),
                              fit: BoxFit.cover,
                              fadeInDuration: const Duration(milliseconds: 120),
                              placeholder: (_, _) => placeholder,
                              errorWidget: (_, _, _) => placeholder,
                            )
                          : placeholder,
                      if (favorites.contains(it.url))
                        const Positioned(
                          top: 4,
                          right: 4,
                          child: Icon(Icons.star, size: 18, color: AppColors.accent),
                        ),
                    ],
                  ),
                ),
              ),
              const SizedBox(height: 4),
              Text(
                it.name,
                maxLines: 2,
                overflow: TextOverflow.ellipsis,
                style: const TextStyle(fontSize: 12),
              ),
            ],
          ),
        );
      },
    );
  }
}
