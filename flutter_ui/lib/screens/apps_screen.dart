import 'dart:typed_data';
import 'package:flutter/material.dart';
import '../bridge/swift_bridge.dart';
import '../models/swift_models.dart';

class AppsScreen extends StatefulWidget {
  const AppsScreen({super.key});

  @override
  State<AppsScreen> createState() => _AppsScreenState();
}

class _AppsScreenState extends State<AppsScreen> with WidgetsBindingObserver {
  List<SandboxUser> _users = const [];
  int _selectedUserId = 0;
  List<SandboxedApp> _apps = const [];
  bool _loading = true;
  bool _busy = false;
  bool _hasStoragePermission = true;
  String _search = '';

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    _initData();
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    super.dispose();
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state == AppLifecycleState.resumed) {
      _refreshStorageAndApps();
    }
  }

  Future<void> _refreshStorageAndApps() async {
    final storage = await SwiftBridge.checkStoragePermission();
    final apps = await SwiftBridge.getVmApps(_selectedUserId);
    if (!mounted) return;
    setState(() {
      _hasStoragePermission = storage;
      _apps = apps;
    });
  }

  Future<void> _initData() async {
    setState(() => _loading = true);
    final storage = await SwiftBridge.checkStoragePermission();
    final users = await SwiftBridge.getUsers();
    final activeId = users.isNotEmpty
        ? (users.any((u) => u.id == _selectedUserId)
            ? _selectedUserId
            : users.first.id)
        : 0;
    final apps = await SwiftBridge.getVmApps(activeId);
    if (!mounted) return;
    setState(() {
      _hasStoragePermission = storage;
      _users = users;
      _selectedUserId = activeId;
      _apps = apps;
      _loading = false;
    });
  }

  Future<void> _reloadApps() async {
    final apps = await SwiftBridge.getVmApps(_selectedUserId);
    if (!mounted) return;
    setState(() => _apps = apps);
  }

  Future<void> _createUser() async {
    final created = await SwiftBridge.createUser();
    if (created == null || !mounted) return;
    await _initData();
    if (!mounted) return;
    setState(() => _selectedUserId = created.id);
    await _reloadApps();
  }

  Future<void> _renameUser(SandboxUser user) async {
    final controller = TextEditingController(text: user.name);
    final nextName = await showDialog<String>(
      context: context,
      builder: (ctx) => AlertDialog(
        title: const Text('Rename Sandbox User'),
        content: TextField(
          controller: controller,
          decoration: const InputDecoration(labelText: 'User Remark'),
          autofocus: true,
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(ctx),
            child: const Text('Cancel'),
          ),
          FilledButton(
            onPressed: () => Navigator.pop(ctx, controller.text),
            child: const Text('Save'),
          ),
        ],
      ),
    );
    if (nextName == null || nextName.trim().isEmpty) return;
    await SwiftBridge.setUserRemark(user.id, nextName.trim());
    await _initData();
  }

  Future<void> _launchApp(SandboxedApp app) async {
    setState(() => _busy = true);
    final res = await SwiftBridge.launchApkDetailed(app.packageName, _selectedUserId);
    if (!mounted) return;
    setState(() => _busy = false);
    if (!res.success) {
      await showDialog<void>(
        context: context,
        builder: (dCtx) => AlertDialog(
          title: Text('Launch Failed • ${app.name}'),
          content: Text(
            res.msg.isEmpty
                ? 'Unable to start ${app.packageName}. Check Tools -> Diagnostics Log for details.'
                : '${res.msg}\n\nYou can also inspect Tools -> Diagnostics Log.',
          ),
          actions: [
            TextButton(
              onPressed: () => Navigator.pop(dCtx),
              child: const Text('OK'),
            ),
          ],
        ),
      );
    }
  }

  Future<void> _openInstallerSheet() async {
    await showModalBottomSheet<void>(
      context: context,
      isScrollControlled: true,
      backgroundColor: const Color(0xFF111827),
      shape: const RoundedRectangleBorder(
        borderRadius: BorderRadius.vertical(top: Radius.circular(20)),
      ),
      builder: (ctx) => _InstallAppSheet(
        userId: _selectedUserId,
        onInstalled: (result) async {
          if (result.success) {
            _showSnack(result.msg);
            await _initData();
          } else {
            await showDialog<void>(
              context: context,
              builder: (dCtx) => AlertDialog(
                title: const Text('Clone Failed'),
                content: Text(
                  result.msg.isEmpty ? 'Unknown installation error' : result.msg,
                ),
                actions: [
                  TextButton(
                    onPressed: () => Navigator.pop(dCtx),
                    child: const Text('OK'),
                  ),
                ],
              ),
            );
          }
        },
      ),
    );
  }

  void _showAppActions(SandboxedApp app) {
    showModalBottomSheet<void>(
      context: context,
      backgroundColor: const Color(0xFF111827),
      shape: const RoundedRectangleBorder(
        borderRadius: BorderRadius.vertical(top: Radius.circular(20)),
      ),
      builder: (ctx) => SafeArea(
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            ListTile(
              leading: _AppIcon(bytes: app.iconBytes, size: 40),
              title: Text(app.name, maxLines: 1, overflow: TextOverflow.ellipsis),
              subtitle: Text(
                app.packageName,
                style: const TextStyle(fontSize: 12, color: Colors.white60),
              ),
            ),
            const Divider(height: 1),
            ListTile(
              leading: const Icon(Icons.play_arrow_rounded, color: Color(0xFF38BDF8)),
              title: const Text('Launch App'),
              onTap: () {
                Navigator.pop(ctx);
                _launchApp(app);
              },
            ),
            ListTile(
              leading: const Icon(Icons.add_to_home_screen_rounded),
              title: const Text('Create Shortcut'),
              onTap: () async {
                Navigator.pop(ctx);
                await _promptShortcut(app);
              },
            ),
            ListTile(
              leading: const Icon(Icons.cleaning_services_outlined),
              title: const Text('Clear Data'),
              onTap: () async {
                Navigator.pop(ctx);
                setState(() => _busy = true);
                final msg =
                    await SwiftBridge.clearApkData(app.packageName, _selectedUserId);
                if (!mounted) return;
                setState(() => _busy = false);
                _showSnack(msg.isEmpty ? 'Data cleared' : msg);
              },
            ),
            ListTile(
              leading: const Icon(Icons.stop_circle_outlined, color: Color(0xFFFB923C)),
              title: const Text('Force Stop'),
              onTap: () async {
                Navigator.pop(ctx);
                await SwiftBridge.stopApk(app.packageName, _selectedUserId);
                _showSnack('Stopped ${app.name}');
              },
            ),
            ListTile(
              leading: const Icon(Icons.delete_outline_rounded, color: Colors.redAccent),
              title: const Text('Uninstall', style: TextStyle(color: Colors.redAccent)),
              onTap: () async {
                Navigator.pop(ctx);
                await _confirmUninstall(app);
              },
            ),
          ],
        ),
      ),
    );
  }

  Future<void> _promptShortcut(SandboxedApp app) async {
    final ctrl = TextEditingController(text: '${app.name} $_selectedUserId');
    final label = await showDialog<String>(
      context: context,
      builder: (ctx) => AlertDialog(
        title: const Text('Create Shortcut'),
        content: TextField(
          controller: ctrl,
          decoration: const InputDecoration(labelText: 'Shortcut Label'),
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(ctx),
            child: const Text('Cancel'),
          ),
          FilledButton(
            onPressed: () => Navigator.pop(ctx, ctrl.text),
            child: const Text('Create'),
          ),
        ],
      ),
    );
    if (label == null || label.trim().isEmpty) return;
    final ok = await SwiftBridge.createShortcut(
      app.packageName,
      label.trim(),
      _selectedUserId,
    );
    _showSnack(ok ? 'Shortcut requested' : 'Shortcut not supported on launcher');
  }

  Future<void> _confirmUninstall(SandboxedApp app) async {
    final confirmed = await showDialog<bool>(
      context: context,
      builder: (ctx) => AlertDialog(
        title: const Text('Uninstall App'),
        content: Text('Remove ${app.name} from User $_selectedUserId?'),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(ctx, false),
            child: const Text('Cancel'),
          ),
          FilledButton(
            onPressed: () => Navigator.pop(ctx, true),
            child: const Text('Uninstall'),
          ),
        ],
      ),
    );
    if (confirmed != true) return;
    setState(() => _busy = true);
    final msg = await SwiftBridge.uninstallApk(app.packageName, _selectedUserId);
    await _reloadApps();
    if (!mounted) return;
    setState(() => _busy = false);
    _showSnack(msg.isEmpty ? 'Uninstalled ${app.name}' : msg);
  }

  void _showSnack(String msg) {
    if (!mounted || msg.isEmpty) return;
    ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text(msg)));
  }

  @override
  Widget build(BuildContext context) {
    final filtered = _apps
        .where((a) =>
            _search.isEmpty ||
            a.name.toLowerCase().contains(_search.toLowerCase()) ||
            a.packageName.toLowerCase().contains(_search.toLowerCase()))
        .toList();

    return Scaffold(
      appBar: AppBar(
        title: const Row(
          children: [
            Icon(Icons.bolt_rounded, color: Color(0xFFFB923C)),
            SizedBox(width: 8),
            Text('Swift Engine'),
          ],
        ),
        actions: [
          IconButton(
            icon: const Icon(Icons.refresh_rounded),
            onPressed: _initData,
            tooltip: 'Refresh',
          ),
        ],
      ),
      floatingActionButton: FloatingActionButton.extended(
        onPressed: _busy ? null : _openInstallerSheet,
        icon: const Icon(Icons.add_rounded),
        label: const Text('Install App'),
      ),
      body: Stack(
        children: [
          Column(
            children: [
              if (!_hasStoragePermission)
                Container(
                  margin: const EdgeInsets.fromLTRB(16, 8, 16, 4),
                  padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 10),
                  decoration: BoxDecoration(
                    color: const Color(0xFF7C2D12),
                    borderRadius: BorderRadius.circular(12),
                  ),
                  child: Row(
                    children: [
                      const Icon(Icons.folder_off_outlined, size: 20),
                      const SizedBox(width: 10),
                      const Expanded(
                        child: Text(
                          'Grant All Files Access so cloned apps run properly.',
                          style: TextStyle(fontSize: 12.5),
                        ),
                      ),
                      TextButton(
                        onPressed: () async {
                          final ok = await SwiftBridge.requestStoragePermission();
                          if (mounted) setState(() => _hasStoragePermission = ok);
                        },
                        child: const Text('Grant'),
                      ),
                    ],
                  ),
                ),
              SizedBox(
                height: 48,
                child: ListView(
                  scrollDirection: Axis.horizontal,
                  padding: const EdgeInsets.symmetric(horizontal: 16),
                  children: [
                    for (final user in _users)
                      Padding(
                        padding: const EdgeInsets.only(right: 8),
                        child: InputChip(
                          label: Text(user.name),
                          selected: user.id == _selectedUserId,
                          onPressed: () async {
                            setState(() => _selectedUserId = user.id);
                            await _reloadApps();
                          },
                          onDeleted: user.id > 0
                              ? () async {
                                  await SwiftBridge.deleteUser(user.id);
                                  if (!mounted) return;
                                  if (_selectedUserId == user.id) {
                                    _selectedUserId = 0;
                                  }
                                  await _initData();
                                }
                              : null,
                        ),
                      ),
                    ActionChip(
                      avatar: const Icon(Icons.person_add_alt_1_rounded, size: 18),
                      label: const Text('Add User'),
                      onPressed: _createUser,
                    ),
                    if (_users.any((u) => u.id == _selectedUserId))
                      Padding(
                        padding: const EdgeInsets.only(left: 8),
                        child: ActionChip(
                          avatar: const Icon(Icons.edit_outlined, size: 16),
                          label: const Text('Rename'),
                          onPressed: () {
                            final current =
                                _users.firstWhere((u) => u.id == _selectedUserId);
                            _renameUser(current);
                          },
                        ),
                      ),
                  ],
                ),
              ),
              Padding(
                padding: const EdgeInsets.fromLTRB(16, 8, 16, 8),
                child: TextField(
                  decoration: InputDecoration(
                    hintText: 'Search sandboxed apps...',
                    prefixIcon: const Icon(Icons.search_rounded),
                    isDense: true,
                    filled: true,
                    fillColor: const Color(0xFF151C2C),
                    border: OutlineInputBorder(
                      borderRadius: BorderRadius.circular(14),
                      borderSide: BorderSide.none,
                    ),
                  ),
                  onChanged: (v) => setState(() => _search = v.trim()),
                ),
              ),
              Expanded(
                child: _loading
                    ? const Center(child: CircularProgressIndicator())
                    : filtered.isEmpty
                        ? Center(
                            child: Column(
                              mainAxisSize: MainAxisSize.min,
                              children: [
                                const Icon(
                                  Icons.apps_outage_rounded,
                                  size: 56,
                                  color: Colors.white30,
                                ),
                                const SizedBox(height: 12),
                                Text(
                                  _apps.isEmpty
                                      ? 'No apps cloned in User $_selectedUserId yet'
                                      : 'No matching apps',
                                  style: const TextStyle(color: Colors.white60),
                                ),
                              ],
                            ),
                          )
                        : GridView.builder(
                            padding: const EdgeInsets.fromLTRB(16, 8, 16, 92),
                            gridDelegate:
                                const SliverGridDelegateWithFixedCrossAxisCount(
                              crossAxisCount: 4,
                              crossAxisSpacing: 12,
                              mainAxisSpacing: 14,
                              childAspectRatio: 0.78,
                            ),
                            itemCount: filtered.length,
                            itemBuilder: (ctx, idx) {
                              final app = filtered[idx];
                              return InkWell(
                                borderRadius: BorderRadius.circular(14),
                                onTap: () => _launchApp(app),
                                onLongPress: () => _showAppActions(app),
                                child: Column(
                                  mainAxisAlignment: MainAxisAlignment.center,
                                  children: [
                                    _AppIcon(bytes: app.iconBytes, size: 54),
                                    const SizedBox(height: 6),
                                    Text(
                                      app.name,
                                      maxLines: 2,
                                      textAlign: TextAlign.center,
                                      overflow: TextOverflow.ellipsis,
                                      style: const TextStyle(fontSize: 11.5),
                                    ),
                                  ],
                                ),
                              );
                            },
                          ),
              ),
            ],
          ),
          if (_busy)
            Container(
              color: Colors.black54,
              child: const Center(child: CircularProgressIndicator()),
            ),
        ],
      ),
    );
  }
}

class _InstallAppSheet extends StatefulWidget {
  final int userId;
  final Future<void> Function(ActionResult result) onInstalled;

  const _InstallAppSheet({required this.userId, required this.onInstalled});

  @override
  State<_InstallAppSheet> createState() => _InstallAppSheetState();
}

class _InstallAppSheetState extends State<_InstallAppSheet> {
  List<HostApp> _hostApps = const [];
  bool _loading = true;
  bool _installing = false;
  String _query = '';

  @override
  void initState() {
    super.initState();
    _load();
  }

  Future<void> _load({bool forceRefresh = false}) async {
    setState(() => _loading = true);
    final apps = await SwiftBridge.getHostApps(
      widget.userId,
      forceRefresh: forceRefresh,
    );
    if (!mounted) return;
    setState(() {
      _hostApps = apps;
      _loading = false;
    });
  }

  Future<void> _installSource(String source) async {
    setState(() => _installing = true);
    final result = await SwiftBridge.installApk(source, widget.userId);
    if (!mounted) return;
    Navigator.pop(context);
    await widget.onInstalled(result);
  }

  Future<void> _pickApk() async {
    final uri = await SwiftBridge.pickApkFile();
    if (uri == null || uri.isEmpty || !mounted) return;
    await _installSource(uri);
  }

  @override
  Widget build(BuildContext context) {
    final items = _hostApps
        .where((a) =>
            _query.isEmpty ||
            a.name.toLowerCase().contains(_query.toLowerCase()) ||
            a.packageName.toLowerCase().contains(_query.toLowerCase()))
        .toList();

    return DraggableScrollableSheet(
      initialChildSize: 0.85,
      minChildSize: 0.5,
      maxChildSize: 0.95,
      expand: false,
      builder: (ctx, scrollCtrl) => Column(
        children: [
          Padding(
            padding: const EdgeInsets.fromLTRB(16, 16, 16, 8),
            child: Row(
              children: [
                Expanded(
                  child: Text(
                    'Clone App to User ${widget.userId}',
                    style: Theme.of(context).textTheme.titleMedium,
                  ),
                ),
                IconButton(
                  onPressed: (_loading || _installing)
                      ? null
                      : () => _load(forceRefresh: true),
                  icon: const Icon(Icons.refresh_rounded),
                  tooltip: 'Rescan installed apps',
                ),
                FilledButton.tonalIcon(
                  onPressed: _installing ? null : _pickApk,
                  icon: const Icon(Icons.folder_open_rounded, size: 18),
                  label: const Text('APK File'),
                ),
              ],
            ),
          ),
          Padding(
            padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 6),
            child: TextField(
              decoration: InputDecoration(
                hintText: 'Filter installed apps...',
                prefixIcon: const Icon(Icons.search_rounded),
                isDense: true,
                filled: true,
                fillColor: const Color(0xFF1E293B),
                border: OutlineInputBorder(
                  borderRadius: BorderRadius.circular(12),
                  borderSide: BorderSide.none,
                ),
              ),
              onChanged: (v) => setState(() => _query = v.trim()),
            ),
          ),
          Expanded(
            child: _loading || _installing
                ? const Center(child: CircularProgressIndicator())
                : ListView.builder(
                    controller: scrollCtrl,
                    itemCount: items.length,
                    itemBuilder: (ctx, idx) {
                      final app = items[idx];
                      return ListTile(
                        leading: _AppIcon(bytes: app.iconBytes, size: 42),
                        title: Text(app.name, maxLines: 1, overflow: TextOverflow.ellipsis),
                        subtitle: Text(
                          app.packageName,
                          style: const TextStyle(fontSize: 12, color: Colors.white60),
                        ),
                        trailing: app.isInstall
                            ? const Chip(label: Text('Cloned'))
                            : FilledButton(
                                onPressed: () => _installSource(app.packageName),
                                child: const Text('Clone'),
                              ),
                      );
                    },
                  ),
          ),
        ],
      ),
    );
  }
}

class _AppIcon extends StatelessWidget {
  final Uint8List? bytes;
  final double size;

  const _AppIcon({required this.bytes, required this.size});

  @override
  Widget build(BuildContext context) {
    if (bytes == null || bytes!.isEmpty) {
      return Container(
        width: size,
        height: size,
        decoration: BoxDecoration(
          color: const Color(0xFF1E293B),
          borderRadius: BorderRadius.circular(14),
        ),
        child: const Icon(Icons.android_rounded, color: Colors.white54),
      );
    }
    return ClipRRect(
      borderRadius: BorderRadius.circular(14),
      child: Image.memory(
        bytes!,
        width: size,
        height: size,
        fit: BoxFit.cover,
        gaplessPlayback: true,
      ),
    );
  }
}
