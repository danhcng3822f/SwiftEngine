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
  WorkProfileStatus _workStatus = const WorkProfileStatus();
  bool _loading = true;

  @override
  void initState() {
    super.initState();
    _load();
  }

  Future<void> _load() async {
    final s = await SwiftBridge.getSettings();
    final ws = await SwiftBridge.getWorkProfileStatus();
    if (!mounted) return;
    setState(() {
      _settings = s;
      _workStatus = ws;
      _loading = false;
    });
  }

  Future<void> _update(String key, bool val, EngineSettings next) async {
    setState(() => _settings = next);
    await SwiftBridge.setSetting(key, val);
  }

  Future<void> _confirmDeleteWorkProfile() async {
    final yes = await showDialog<bool>(
      context: context,
      builder: (ctx) => AlertDialog(
        title: const Text('Remove Work Profile'),
        content: const Text(
          'This will wipe all apps and data inside Swift Work Space. Your Personal Profile apps remain untouched.',
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(ctx, false),
            child: const Text('Cancel'),
          ),
          FilledButton(
            onPressed: () => Navigator.pop(ctx, true),
            child: const Text('Remove'),
          ),
        ],
      ),
    );
    if (yes != true) return;
    final res = await SwiftBridge.deleteWorkProfile();
    if (!mounted) return;
    ScaffoldMessenger.of(context).showSnackBar(
      SnackBar(content: Text(res.msg.isEmpty ? 'Work Profile removed' : res.msg)),
    );
    await _load();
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
                          'Show floating ImGui menu inside sandboxed & Work Profile games',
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
                        title: const Text('Auto-Start Work Overlay'),
                        subtitle: const Text(
                          'Automatically show floating ImGui pill when launching Work Profile apps',
                        ),
                        value: _settings.workOverlayAutoStart,
                        onChanged: (v) => _update(
                          'workOverlayAutoStart',
                          v,
                          _settings.copyWith(workOverlayAutoStart: v),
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
                  child: Column(
                    children: [
                      ListTile(
                        leading: const Icon(
                          Icons.layers_rounded,
                          color: Color(0xFF38BDF8),
                        ),
                        title: const Text('Floating ImGui Overlay'),
                        subtitle: Text(
                          _workStatus.overlayPermissionGranted
                              ? (_workStatus.overlayRunning
                                  ? 'Running over apps right now'
                                  : 'Permission granted — tap Start to display')
                              : 'Requires Display Over Other Apps permission',
                        ),
                        trailing: FilledButton.tonal(
                          onPressed: () async {
                            if (!_workStatus.overlayPermissionGranted) {
                              await SwiftBridge.requestOverlayPermission();
                            } else {
                              await SwiftBridge.setFloatingOverlayActive(
                                !_workStatus.overlayRunning,
                              );
                            }
                            await _load();
                          },
                          child: Text(
                            !_workStatus.overlayPermissionGranted
                                ? 'Grant'
                                : (_workStatus.overlayRunning ? 'Stop' : 'Start'),
                          ),
                        ),
                      ),
                      if (_workStatus.hasWorkProfile) ...[
                        const Divider(height: 1),
                        ListTile(
                          leading: const Icon(Icons.sync_rounded),
                          title: const Text('Repair / Sync Work Profile'),
                          subtitle: const Text(
                            'Re-apply cross-profile bridge filters and Google services',
                          ),
                          trailing: OutlinedButton(
                            onPressed: () async {
                              final res = await SwiftBridge.repairWorkProfile();
                              if (!context.mounted) return;
                              ScaffoldMessenger.of(context).showSnackBar(
                                SnackBar(content: Text(res.msg)),
                              );
                              await _load();
                            },
                            child: const Text('Sync'),
                          ),
                        ),
                        const Divider(height: 1),
                        ListTile(
                          leading: const Icon(
                            Icons.delete_forever_outlined,
                            color: Colors.redAccent,
                          ),
                          title: const Text(
                            'Remove Work Profile',
                            style: TextStyle(color: Colors.redAccent),
                          ),
                          subtitle: const Text(
                            'Delete Swift Work Space and all cloned Work apps',
                          ),
                          onTap: _confirmDeleteWorkProfile,
                        ),
                      ],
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
