import 'package:flutter/services.dart';
import 'package:material_ui/material_ui.dart';
import 'package:media_kit/media_kit.dart';

import 'data/store.dart';
import 'ui/home_screen.dart';
import 'ui/theme.dart';

const appName = 'VIP Player';

Future<void> main() async {
  WidgetsFlutterBinding.ensureInitialized();
  MediaKit.ensureInitialized();
  await Store.init();
  runApp(const VipPlayerApp());
}

class VipPlayerApp extends StatelessWidget {
  const VipPlayerApp({super.key});

  @override
  Widget build(BuildContext context) {
    return Shortcuts(
      // TV remotes send "select" for OK; treat it like Enter everywhere.
      shortcuts: <LogicalKeySet, Intent>{LogicalKeySet(LogicalKeyboardKey.select): const ActivateIntent()},
      child: MaterialApp(
        title: appName,
        debugShowCheckedModeBanner: false,
        theme: buildTheme(),
        home: const HomeScreen(),
      ),
    );
  }
}
