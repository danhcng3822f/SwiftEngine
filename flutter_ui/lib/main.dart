import 'package:flutter/material.dart';
import 'screens/accounts_screen.dart';
import 'screens/apps_screen.dart';
import 'screens/settings_screen.dart';
import 'screens/tools_screen.dart';

void main() {
  WidgetsFlutterBinding.ensureInitialized();
  runApp(const SwiftEngineApp());
}

class SwiftEngineApp extends StatelessWidget {
  const SwiftEngineApp({super.key});

  @override
  Widget build(BuildContext context) {
    final baseScheme = ColorScheme.fromSeed(
      seedColor: const Color(0xFF38BDF8),
      brightness: Brightness.dark,
    ).copyWith(
      primary: const Color(0xFF38BDF8),
      secondary: const Color(0xFFFB923C),
      surface: const Color(0xFF0F172A),
    );

    return MaterialApp(
      title: 'Swift Engine',
      debugShowCheckedModeBanner: false,
      theme: ThemeData(
        useMaterial3: true,
        colorScheme: baseScheme,
        scaffoldBackgroundColor: const Color(0xFF090D16),
        cardColor: const Color(0xFF111827),
        appBarTheme: const AppBarTheme(
          backgroundColor: Color(0xFF090D16),
          elevation: 0,
        ),
      ),
      home: const _SwiftHomeShell(),
    );
  }
}

class _SwiftHomeShell extends StatefulWidget {
  const _SwiftHomeShell();

  @override
  State<_SwiftHomeShell> createState() => _SwiftHomeShellState();
}

class _SwiftHomeShellState extends State<_SwiftHomeShell> {
  int _tabIndex = 0;

  @override
  Widget build(BuildContext context) {
    final screens = [
      const AppsScreen(),
      AccountsScreen(onOpenGmsTab: () => setState(() => _tabIndex = 2)),
      const ToolsScreen(),
      const SettingsScreen(),
    ];

    return Scaffold(
      body: IndexedStack(index: _tabIndex, children: screens),
      bottomNavigationBar: NavigationBar(
        backgroundColor: const Color(0xFF0F172A),
        selectedIndex: _tabIndex,
        onDestinationSelected: (i) => setState(() => _tabIndex = i),
        destinations: const [
          NavigationDestination(
            icon: Icon(Icons.grid_view_rounded),
            label: 'Apps',
          ),
          NavigationDestination(
            icon: Icon(Icons.account_circle_outlined),
            label: 'Accounts',
          ),
          NavigationDestination(
            icon: Icon(Icons.shield_moon_outlined),
            label: 'Tools',
          ),
          NavigationDestination(
            icon: Icon(Icons.tune_rounded),
            label: 'Settings',
          ),
        ],
      ),
    );
  }
}
