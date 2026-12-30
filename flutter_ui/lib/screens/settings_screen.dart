import 'package:flutter/material.dart';
import '../bridge/swift_bridge.dart';
import '../models/swift_models.dart';

class SettingsScreen extends StatefulWidget {
  const SettingsScreen({super.key});

  @override
  State<SettingsScreen> createState() => _SettingsScreenState();
}

class _SettingsScreenState extends State<SettingsScreen> {
  EngineSettings _settings = const EngineSettings();
  bool _loading = true;

  @override
  void initState() {
    super.initState();
    _load();
  }

  Future<void> _load() async {
    final s = await SwiftBridge.getSettings();
    if (!mounted) return;
    setState(() {
      _settings = s;
      _loading = false;
    });
  }

  Future<void> _update(String key, bool val, EngineSettings next) async {
    setState(() => _settings = next);
    await SwiftBridge.setSetting(key, val);
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(title: const Text('Swift Engine Settings')),
      body: _loading
          ? const Center(child: CircularProgressIndicator())
          : ListView(
              padding: const EdgeInsets.all(16),
              children: [
                Card(
                  child: Column(
                    children: [
                      SwitchListTile(
                        title: const Text('Swift In-Game Menu (ImGui)'),
                        subtitle: const Text(
                          'Show floating ImGui menu inside sandboxed apps & games',
                        ),
                        value: _settings.imguiMenuEnable,
                        onChanged: (v) => _update(
                          'imguiMenuEnable',
                          v,
                          _settings.copyWith(imguiMenuEnable: v),
                        ),
                      ),
                      const Divider(height: 1),
                      SwitchListTile(
                        title: const Text('Hide Root'),
                        subtitle: const Text(
                          'Mask su/magisk and root filesystem artifacts from clones',
                        ),
                        value: _settings.hideRoot,
                        onChanged: (v) => _update(
                          'hideRoot',
                          v,
                          _settings.copyWith(hideRoot: v),
                        ),
                      ),
                      const Divider(height: 1),
                      SwitchListTile(
                        title: const Text('Disable FLAG_SECURE'),
                        subtitle: const Text(
                          'Allow screenshots & screen recording in protected virtual apps',
                        ),
                        value: _settings.disableFlagSecure,
                        onChanged: (v) => _update(
                          'disableFlagSecure',
                          v,
                          _settings.copyWith(disableFlagSecure: v),
                        ),
                      ),
                      const Divider(height: 1),
                      SwitchListTile(
                        title: const Text('Background Daemon'),
                        subtitle: const Text(
                          'Keep sandbox core service alive in background notification',
                        ),
                        value: _settings.daemonEnable,
                        onChanged: (v) => _update(
                          'daemonEnable',
                          v,
                          _settings.copyWith(daemonEnable: v),
                        ),
                      ),
                      const Divider(height: 1),
                      SwitchListTile(
                        title: const Text('Ad Blocker'),
                        subtitle: const Text('Block common ad requests inside virtualized apps'),
                        value: _settings.adBlock,
                        onChanged: (v) => _update(
                          'adBlock',
                          v,
                          _settings.copyWith(adBlock: v),
                        ),
                      ),
                      const Divider(height: 1),
                      SwitchListTile(
                        title: const Text('Shortcut Permission Prompts'),
                        subtitle: const Text(
                          'Show launcher shortcut helper reminders when creating icons',
                        ),
                        value: _settings.showShortcutPermissionDialog,
                        onChanged: (v) => _update(
                          'showShortcutPermissionDialog',
                          v,
                          _settings.copyWith(showShortcutPermissionDialog: v),
                        ),
                      ),
                    ],
                  ),
                ),
                const SizedBox(height: 14),
                Card(
                  child: ListTile(
                    leading: const Icon(Icons.folder_special_outlined),
                    title: const Text('Storage Access Permission'),
                    subtitle: const Text('Ensure All Files Access is granted for OBBS & APKs'),
                    trailing: FilledButton.tonal(
                      onPressed: () async {
                        final ok = await SwiftBridge.requestStoragePermission();
                        if (!context.mounted) return;
                        ScaffoldMessenger.of(context).showSnackBar(
                          SnackBar(
                            content: Text(
                              ok ? 'Storage permission active' : 'Permission not granted yet',
                            ),
                          ),
                        );
                      },
                      child: const Text('Check'),
                    ),
                  ),
                ),
              ],
            ),
    );
  }
}
