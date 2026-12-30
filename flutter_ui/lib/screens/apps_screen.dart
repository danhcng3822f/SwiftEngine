import 'dart:typed_data';
import 'package:flutter/material.dart';
import '../bridge/swift_bridge.dart';
import '../models/swift_models.dart';

enum _SpaceMode { workProfile, sandbox }

class AppsScreen extends StatefulWidget {
  const AppsScreen({super.key});

  @override
  State<AppsScreen> createState() => _AppsScreenState();
}

class _AppsScreenState extends State<AppsScreen> with WidgetsBindingObserver {
  _SpaceMode _mode = _SpaceMode.sandbox;
  bool _modeInitialized = false;

  // Work Profile state
  WorkProfileStatus _workStatus = const WorkProfileStatus();
  List<WorkProfileApp> _workApps = const [];

  // Sandbox (BlackBox) state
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
      _refreshOnResume();
    }
  }

  Future<void> _refreshOnResume() async {
    final storage = await SwiftBridge.checkStoragePermission();
    final workStatus = await SwiftBridge.getWorkProfileStatus();
    final workApps = workStatus.hasWorkProfile
        ? await SwiftBridge.getWorkProfileApps()
        : const <WorkProfileApp>[];
    final apps = await SwiftBridge.getVmApps(_selectedUserId);
    if (!mounted) return;
    setState(() {
      _hasStoragePermission = storage;
      _workStatus = workStatus;
      _workApps = workApps;
      _apps = apps;
    });
  }

  Future<void> _initData() async {
    setState(() => _loading = true);
    final storage = await SwiftBridge.checkStoragePermission();
    final workStatus = await SwiftBridge.getWorkProfileStatus();
    final workApps = workStatus.hasWorkProfile
        ? await SwiftBridge.getWorkProfileApps()
        : const <WorkProfileApp>[];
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
      _workStatus = workStatus;
      _workApps = workApps;
      if (!_modeInitialized) {
        // Default to Parallel-Space-style instant Sandbox (no APK reinstall dialog);
        // switch to Work Profile automatically only if already opened inside Work Profile.
        _mode = workStatus.isInsideWorkProfile
            ? _SpaceMode.workProfile
            : _SpaceMode.sandbox;
        _modeInitialized = true;
      }
      _users = users;
      _selectedUserId = activeId;
      _apps = apps;
      _loading = false;
    });
  }

  Future<void> _reloadWorkApps() async {
    final workStatus = await SwiftBridge.getWorkProfileStatus();
    final workApps = workStatus.hasWorkProfile
        ? await SwiftBridge.getWorkProfileApps()
        : const <WorkProfileApp>[];
    if (!mounted) return;
    setState(() {
      _workStatus = workStatus;
      _workApps = workApps;
    });
  }

  Future<void> _reloadSandboxApps() async {
    final apps = await SwiftBridge.getVmApps(_selectedUserId);
    if (!mounted) return;
    setState(() => _apps = apps);
  }

  Future<void> _provisionWorkProfile() async {
    setState(() => _busy = true);
    final res = await SwiftBridge.provisionWorkProfile();
    if (!mounted) return;
    setState(() => _busy = false);
    if (res.msg.isNotEmpty) {
      if (res.showDialog) {
        await _showAlert('Work Profile Setup', res.msg);
      } else {
        _showSnack(res.msg);
      }
    }
    await _reloadWorkApps();
  }

  Future<void> _launchWorkApp(WorkProfileApp app) async {
    setState(() => _busy = true);
    final res = await SwiftBridge.launchWorkProfileApp(app.packageName);
    if (!mounted) return;
    setState(() => _busy = false);
    if (!res.success) {
      await _showAlert('Launch Failed • ${app.name}', res.msg);
    }
    await _reloadWorkApps();
  }

  Future<void> _toggleWorkOverlay() async {
    if (!_workStatus.overlayPermissionGranted) {
      final granted = await SwiftBridge.requestOverlayPermission();
      if (!mounted) return;
      if (!granted) {
        _showSnack('Grant "Display over other apps" to show ImGui overlay');
        await _reloadWorkApps();
        return;
      }
    }
    final nextActive = !_workStatus.overlayRunning;
    final running = await SwiftBridge.setFloatingOverlayActive(nextActive);
    if (!mounted) return;
    await _reloadWorkApps();
    _showSnack(
      running ? 'Floating ImGui overlay enabled' : 'Floating ImGui overlay stopped',
    );
  }

  Future<void> _runWorkAction(Future<ActionResult> Function() fn) async {
    setState(() => _busy = true);
    final res = await fn();
    if (!mounted) return;
    setState(() => _busy = false);
    if (res.msg.isNotEmpty) {
      if (res.showDialog) {
        await _showAlert('Work Profile', res.msg);
      } else {
        _showSnack(res.msg);
      }
    }
    await _reloadWorkApps();
  }

  Future<void> _openWorkInstallerSheet() async {
    if (!_workStatus.hasWorkProfile) {
      await _provisionWorkProfile();
      return;
    }
    await showModalBottomSheet<void>(
      context: context,
      isScrollControlled: true,
      backgroundColor: const Color(0xFF111827),
      shape: const RoundedRectangleBorder(
        borderRadius: BorderRadius.vertical(top: Radius.circular(20)),
      ),
      builder: (ctx) => _InstallWorkAppSheet(
        onCompleted: (result) async {
          if (result.success) {
            _showSnack(result.msg.isEmpty ? 'Cloned to Work Profile' : result.msg);
            await _reloadWorkApps();
          } else {
            await _showAlert(
              'Work Profile Clone',
              result.msg.isEmpty ? 'Unable to clone app' : result.msg,
            );
          }
        },
      ),
    );
  }

  void _showWorkAppActions(WorkProfileApp app) {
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
                '${app.packageName}${app.isFrozen ? " • Frozen" : ""}',
                style: const TextStyle(fontSize: 12, color: Colors.white60),
              ),
            ),
            const Divider(height: 1),
            ListTile(
              leading: const Icon(Icons.play_arrow_rounded, color: Color(0xFF38BDF8)),
              title: Text(app.isFrozen ? 'Unfreeze & Launch' : 'Launch in Work Profile'),
              onTap: () {
                Navigator.pop(ctx);
                _launchWorkApp(app);
              },
            ),
            ListTile(
              leading: Icon(
                app.isFrozen ? Icons.wb_sunny_outlined : Icons.ac_unit_rounded,
                color: const Color(0xFFFB923C),
              ),
              title: Text(app.isFrozen ? 'Unfreeze App' : 'Freeze App'),
              onTap: () {
                Navigator.pop(ctx);
                _runWorkAction(
                  () => SwiftBridge.setWorkProfileAppFrozen(
                    app.packageName,
                    !app.isFrozen,
                  ),
                );
              },
            ),
            ListTile(
              leading: const Icon(Icons.shop_rounded, color: Color(0xFF34D399)),
              title: const Text('Open in Work Play Store'),
              onTap: () {
                Navigator.pop(ctx);
                _runWorkAction(
                  () => SwiftBridge.openWorkPlayStore(packageName: app.packageName),
                );
              },
            ),
            ListTile(
              leading: const Icon(Icons.delete_outline_rounded, color: Colors.redAccent),
              title: const Text(
                'Uninstall from Work Profile',
                style: TextStyle(color: Colors.redAccent),
              ),
              onTap: () async {
                Navigator.pop(ctx);
                final yes = await showDialog<bool>(
                  context: context,
                  builder: (dCtx) => AlertDialog(
                    title: const Text('Uninstall Work App'),
                    content: Text('Remove ${app.name} from Work Profile?'),
                    actions: [
                      TextButton(
                        onPressed: () => Navigator.pop(dCtx, false),
                        child: const Text('Cancel'),
                      ),
                      FilledButton(
                        onPressed: () => Navigator.pop(dCtx, true),
                        child: const Text('Uninstall'),
                      ),
                    ],
                  ),
                );
                if (yes == true) {
                  await _runWorkAction(
                    () => SwiftBridge.uninstallWorkProfileApp(app.packageName),
                  );
                }
              },
            ),
          ],
        ),
      ),
    );
  }

  // ---- Sandbox (BlackBox) handlers ----

  Future<void> _createUser() async {
    final created = await SwiftBridge.createUser();
    if (created == null || !mounted) return;
    await _initData();
    if (!mounted) return;
    setState(() => _selectedUserId = created.id);
    await _reloadSandboxApps();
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

  Future<void> _launchSandboxApp(SandboxedApp app) async {
    setState(() => _busy = true);
    final res = await SwiftBridge.launchApkDetailed(app.packageName, _selectedUserId);
    if (!mounted) return;
    setState(() => _busy = false);
    if (!res.success) {
      await _showAlert(
        'Launch Failed • ${app.name}',
        res.msg.isEmpty
            ? 'Unable to start ${app.packageName}. Check Tools -> Diagnostics Log for details.'
            : '${res.msg}\n\nYou can also inspect Tools -> Diagnostics Log.',
      );
    }
  }

  Future<void> _openSandboxInstallerSheet() async {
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
            await _showAlert(
              'Clone Failed',
              result.msg.isEmpty ? 'Unknown installation error' : result.msg,
            );
          }
        },
      ),
    );
  }

  void _showSandboxAppActions(SandboxedApp app) {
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
                _launchSandboxApp(app);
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
    await _reloadSandboxApps();
    if (!mounted) return;
    setState(() => _busy = false);
    _showSnack(msg.isEmpty ? 'Uninstalled ${app.name}' : msg);
  }

  Future<void> _showAlert(String title, String body) async {
    if (!mounted) return;
    await showDialog<void>(
      context: context,
      builder: (dCtx) => AlertDialog(
        title: Text(title),
        content: Text(body),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(dCtx),
            child: const Text('OK'),
          ),
        ],
      ),
    );
  }

  void _showSnack(String msg) {
    if (!mounted || msg.isEmpty) return;
    ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text(msg)));
  }

  @override
  Widget build(BuildContext context) {
    final isWorkMode = _mode == _SpaceMode.workProfile;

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
        onPressed: _busy
            ? null
            : (isWorkMode
                ? _openWorkInstallerSheet
                : _openSandboxInstallerSheet),
        icon: Icon(
          isWorkMode && !_workStatus.hasWorkProfile
              ? Icons.work_outline_rounded
              : Icons.add_rounded,
        ),
        label: Text(
          isWorkMode
              ? (_workStatus.hasWorkProfile ? 'Clone to Work' : 'Setup Work')
              : 'Install App',
        ),
      ),
      body: Stack(
        children: [
          Column(
            children: [
              Padding(
                padding: const EdgeInsets.fromLTRB(16, 4, 16, 10),
                child: SizedBox(
                  width: double.infinity,
                  child: SegmentedButton<_SpaceMode>(
                    segments: const [
                      ButtonSegment<_SpaceMode>(
                        value: _SpaceMode.sandbox,
                        icon: Icon(Icons.layers_rounded, size: 18),
                        label: Text('Sandbox'),
                      ),
                      ButtonSegment<_SpaceMode>(
                        value: _SpaceMode.workProfile,
                        icon: Icon(Icons.work_rounded, size: 18),
                        label: Text('Work Profile'),
                      ),
                    ],
                    selected: {_mode},
                    onSelectionChanged: (next) {
                      if (next.isEmpty) return;
                      setState(() {
                        _mode = next.first;
                        _search = '';
                      });
                    },
                  ),
                ),
              ),
              Expanded(
                child: _loading
                    ? const Center(child: CircularProgressIndicator())
                    : (isWorkMode ? _buildWorkProfileBody() : _buildSandboxBody()),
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

  Widget _buildWorkProfileBody() {
    if (!_workStatus.supported) {
      return Center(
        child: Padding(
          padding: const EdgeInsets.all(24),
          child: Column(
            mainAxisSize: MainAxisSize.min,
            children: [
              const Icon(Icons.work_off_outlined, size: 56, color: Colors.white38),
              const SizedBox(height: 12),
              const Text(
                'Android Work Profile is not supported by this ROM.',
                textAlign: TextAlign.center,
                style: TextStyle(fontSize: 15, fontWeight: FontWeight.w600),
              ),
              const SizedBox(height: 8),
              const Text(
                'Switch to the Sandbox tab to clone apps with BlackBox.',
                textAlign: TextAlign.center,
                style: TextStyle(color: Colors.white60),
              ),
            ],
          ),
        ),
      );
    }

    if (!_workStatus.hasWorkProfile) {
      return ListView(
        padding: const EdgeInsets.fromLTRB(16, 4, 16, 96),
        children: [
          Card(
            child: Padding(
              padding: const EdgeInsets.all(18),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Row(
                    children: [
                      Container(
                        padding: const EdgeInsets.all(10),
                        decoration: BoxDecoration(
                          color: const Color(0xFF0C4A6E),
                          borderRadius: BorderRadius.circular(12),
                        ),
                        child: const Icon(
                          Icons.verified_user_rounded,
                          color: Color(0xFF38BDF8),
                        ),
                      ),
                      const SizedBox(width: 12),
                      const Expanded(
                        child: Column(
                          crossAxisAlignment: CrossAxisAlignment.start,
                          children: [
                            Text(
                              'OS-Native Work Profile',
                              style: TextStyle(
                                fontSize: 16,
                                fontWeight: FontWeight.w700,
                              ),
                            ),
                            SizedBox(height: 2),
                            Text(
                              'Pairip & Anti-Cheat Compatible • Zero Root',
                              style: TextStyle(
                                fontSize: 12,
                                color: Color(0xFF38BDF8),
                              ),
                            ),
                          ],
                        ),
                      ),
                    ],
                  ),
                  const SizedBox(height: 14),
                  const Text(
                    'Creates a real Android Managed Profile with its own UID, '
                    'isolated data, native Google Play Store, and Google Play Games. '
                    'Protected games like The Spike Cross run at full native speed '
                    'without black screens.',
                    style: TextStyle(color: Colors.white70, height: 1.4),
                  ),
                  const SizedBox(height: 16),
                  SizedBox(
                    width: double.infinity,
                    child: FilledButton.icon(
                      onPressed: _busy ? null : _provisionWorkProfile,
                      icon: const Icon(Icons.work_rounded),
                      label: const Text('Create Swift Work Profile'),
                    ),
                  ),
                ],
              ),
            ),
          ),
          const SizedBox(height: 12),
          Card(
            child: ListTile(
              leading: Icon(
                _workStatus.overlayPermissionGranted
                    ? Icons.layers_rounded
                    : Icons.layers_clear_outlined,
                color: _workStatus.overlayPermissionGranted
                    ? const Color(0xFF34D399)
                    : const Color(0xFFFB923C),
              ),
              title: const Text('Floating ImGui Overlay'),
              subtitle: Text(
                _workStatus.overlayPermissionGranted
                    ? 'Overlay permission granted — ready to display over Work games'
                    : 'Optional: grant Display Over Other Apps to float Swift ImGui over games',
              ),
              trailing: FilledButton.tonal(
                onPressed: _toggleWorkOverlay,
                child: Text(
                  _workStatus.overlayPermissionGranted
                      ? (_workStatus.overlayRunning ? 'Stop' : 'Test')
                      : 'Grant',
                ),
              ),
            ),
          ),
        ],
      );
    }

    final filtered = _workApps
        .where((a) =>
            _search.isEmpty ||
            a.name.toLowerCase().contains(_search.toLowerCase()) ||
            a.packageName.toLowerCase().contains(_search.toLowerCase()))
        .toList();

    return Column(
      children: [
        if (!_workStatus.isSwiftOwnerReady)
          Container(
            margin: const EdgeInsets.fromLTRB(16, 0, 16, 8),
            padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 10),
            decoration: BoxDecoration(
              color: const Color(0xFF7C2D12),
              borderRadius: BorderRadius.circular(12),
            ),
            child: Row(
              children: [
                const Icon(Icons.info_outline_rounded, size: 20),
                const SizedBox(width: 10),
                const Expanded(
                  child: Text(
                    'Existing Work Profile detected. Tap Sync or recreate with Swift as Profile Owner.',
                    style: TextStyle(fontSize: 12),
                  ),
                ),
                TextButton(
                  onPressed: () => _runWorkAction(SwiftBridge.repairWorkProfile),
                  child: const Text('Sync'),
                ),
              ],
            ),
          ),
        SizedBox(
          height: 44,
          child: ListView(
            scrollDirection: Axis.horizontal,
            padding: const EdgeInsets.symmetric(horizontal: 16),
            children: [
              Padding(
                padding: const EdgeInsets.only(right: 8),
                child: Chip(
                  avatar: const Icon(
                    Icons.verified_user_rounded,
                    size: 16,
                    color: Color(0xFF34D399),
                  ),
                  label: Text(
                    _workStatus.isInsideWorkProfile ? 'Work Owner' : 'Work Active',
                  ),
                  backgroundColor: const Color(0xFF064E3B),
                ),
              ),
              Padding(
                padding: const EdgeInsets.only(right: 8),
                child: ActionChip(
                  avatar: const Icon(Icons.shop_rounded, size: 17),
                  label: const Text('Play Store'),
                  onPressed: () =>
                      _runWorkAction(() => SwiftBridge.openWorkPlayStore()),
                ),
              ),
              Padding(
                padding: const EdgeInsets.only(right: 8),
                child: ActionChip(
                  avatar: const Icon(Icons.person_add_alt_1_rounded, size: 17),
                  label: const Text('Google Account'),
                  onPressed: () =>
                      _runWorkAction(SwiftBridge.addWorkGoogleAccount),
                ),
              ),
              Padding(
                padding: const EdgeInsets.only(right: 8),
                child: ActionChip(
                  avatar: const Icon(Icons.sports_esports_rounded, size: 17),
                  label: const Text('Play Games'),
                  onPressed: () => _runWorkAction(SwiftBridge.openWorkPlayGames),
                ),
              ),
              Padding(
                padding: const EdgeInsets.only(right: 8),
                child: FilterChip(
                  avatar: Icon(
                    Icons.bolt_rounded,
                    size: 17,
                    color: _workStatus.overlayRunning
                        ? const Color(0xFFFB923C)
                        : null,
                  ),
                  label: Text(
                    _workStatus.overlayRunning ? 'ImGui ON' : 'ImGui Overlay',
                  ),
                  selected: _workStatus.overlayRunning,
                  onSelected: (_) => _toggleWorkOverlay(),
                ),
              ),
              ActionChip(
                avatar: const Icon(Icons.ac_unit_rounded, size: 17),
                label: const Text('Sync Frozen'),
                onPressed: () =>
                    _runWorkAction(SwiftBridge.syncWorkProfileApps),
              ),
            ],
          ),
        ),
        Padding(
          padding: const EdgeInsets.fromLTRB(16, 8, 16, 8),
          child: TextField(
            decoration: InputDecoration(
              hintText: 'Search Work Profile apps...',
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
          child: filtered.isEmpty
              ? Center(
                  child: Column(
                    mainAxisSize: MainAxisSize.min,
                    children: [
                      const Icon(
                        Icons.work_outline_rounded,
                        size: 56,
                        color: Colors.white30,
                      ),
                      const SizedBox(height: 12),
                      Text(
                        _workApps.isEmpty
                            ? 'Tap "Clone to Work" to clone apps natively'
                            : 'No matching Work apps',
                        style: const TextStyle(color: Colors.white60),
                      ),
                    ],
                  ),
                )
              : GridView.builder(
                  padding: const EdgeInsets.fromLTRB(16, 8, 16, 92),
                  gridDelegate: const SliverGridDelegateWithFixedCrossAxisCount(
                    crossAxisCount: 4,
                    crossAxisSpacing: 12,
                    mainAxisSpacing: 14,
                    childAspectRatio: 0.76,
                  ),
                  itemCount: filtered.length,
                  itemBuilder: (ctx, idx) {
                    final app = filtered[idx];
                    return InkWell(
                      borderRadius: BorderRadius.circular(14),
                      onTap: () => _launchWorkApp(app),
                      onLongPress: () => _showWorkAppActions(app),
                      child: Opacity(
                        opacity: app.isFrozen ? 0.52 : 1.0,
                        child: Column(
                          mainAxisAlignment: MainAxisAlignment.center,
                          children: [
                            Stack(
                              clipBehavior: Clip.none,
                              children: [
                                _AppIcon(bytes: app.iconBytes, size: 54),
                                if (app.isFrozen)
                                  const Positioned(
                                    right: -4,
                                    bottom: -4,
                                    child: CircleAvatar(
                                      radius: 10,
                                      backgroundColor: Color(0xFF0C4A6E),
                                      child: Icon(
                                        Icons.ac_unit_rounded,
                                        size: 12,
                                        color: Color(0xFF38BDF8),
                                      ),
                                    ),
                                  ),
                              ],
                            ),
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
                      ),
                    );
                  },
                ),
        ),
      ],
    );
  }

  Widget _buildSandboxBody() {
    final filtered = _apps
        .where((a) =>
            _search.isEmpty ||
            a.name.toLowerCase().contains(_search.toLowerCase()) ||
            a.packageName.toLowerCase().contains(_search.toLowerCase()))
        .toList();

    return Column(
      children: [
        if (!_hasStoragePermission)
          Container(
            margin: const EdgeInsets.fromLTRB(16, 0, 16, 8),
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
                    'Grant All Files Access so sandboxed apps run properly.',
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
                      await _reloadSandboxApps();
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
          child: filtered.isEmpty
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
                  gridDelegate: const SliverGridDelegateWithFixedCrossAxisCount(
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
                      onTap: () => _launchSandboxApp(app),
                      onLongPress: () => _showSandboxAppActions(app),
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
    );
  }
}

class _InstallWorkAppSheet extends StatefulWidget {
  final Future<void> Function(ActionResult result) onCompleted;

  const _InstallWorkAppSheet({required this.onCompleted});

  @override
  State<_InstallWorkAppSheet> createState() => _InstallWorkAppSheetState();
}

class _InstallWorkAppSheetState extends State<_InstallWorkAppSheet> {
  List<HostApp> _hostApps = const [];
  bool _loading = true;
  bool _installing = false;
  String _query = '';

  @override
  void initState() {
    super.initState();
    _load();
  }

  Future<void> _load() async {
    setState(() => _loading = true);
    final apps = await SwiftBridge.getWorkHostApps();
    if (!mounted) return;
    setState(() {
      _hostApps = apps;
      _loading = false;
    });
  }

  Future<void> _clonePackage(String pkg) async {
    setState(() => _installing = true);
    final res = await SwiftBridge.cloneAppToWorkProfile(pkg);
    if (!mounted) return;
    Navigator.pop(context);
    await widget.onCompleted(res);
  }

  Future<void> _pickApk() async {
    final path = await SwiftBridge.pickApkFile();
    if (path == null || path.isEmpty || !mounted) return;
    setState(() => _installing = true);
    final res = await SwiftBridge.installApkToWorkProfile(path);
    if (!mounted) return;
    Navigator.pop(context);
    await widget.onCompleted(res);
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
                    'Clone App to Work Profile',
                    style: Theme.of(context).textTheme.titleMedium,
                  ),
                ),
                IconButton(
                  onPressed: (_loading || _installing) ? null : _load,
                  icon: const Icon(Icons.refresh_rounded),
                  tooltip: 'Refresh',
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
                        title: Text(
                          app.name,
                          maxLines: 1,
                          overflow: TextOverflow.ellipsis,
                        ),
                        subtitle: Text(
                          app.packageName,
                          style: const TextStyle(fontSize: 12, color: Colors.white60),
                        ),
                        trailing: app.isInstall
                            ? const Chip(label: Text('In Work'))
                            : FilledButton(
                                onPressed: () => _clonePackage(app.packageName),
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
