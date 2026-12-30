import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import '../bridge/swift_bridge.dart';
import '../models/swift_models.dart';

class ToolsScreen extends StatefulWidget {
  const ToolsScreen({super.key});

  @override
  State<ToolsScreen> createState() => _ToolsScreenState();
}

class _ToolsScreenState extends State<ToolsScreen> {
  SwiftEngineStatus _status = const SwiftEngineStatus();
  bool _gmsSupported = false;
  List<GmsUserStatus> _gmsUsers = const [];
  List<SandboxUser> _users = const [];
  int _locUserId = 0;
  List<FakeLocationApp> _locApps = const [];
  bool _loading = true;
  bool _busy = false;
  String _search = '';

  @override
  void initState() {
    super.initState();
    _load();
  }

  Future<void> _load() async {
    setState(() => _loading = true);
    final status = await SwiftBridge.getSwiftEngineStatus();
    final gms = await SwiftBridge.getGmsUsers();
    final users = await SwiftBridge.getUsers();
    final targetUserId = users.any((u) => u.id == _locUserId)
        ? _locUserId
        : (users.isNotEmpty ? users.first.id : 0);
    final locApps = await SwiftBridge.getFakeLocationApps(targetUserId);
    if (!mounted) return;
    setState(() {
      _status = status;
      _gmsSupported = gms.supported;
      _gmsUsers = gms.users;
      _users = users;
      _locUserId = targetUserId;
      _locApps = locApps;
      _loading = false;
    });
  }

  Future<void> _selectLocUser(int userId) async {
    setState(() => _locUserId = userId);
    final locApps = await SwiftBridge.getFakeLocationApps(userId);
    if (!mounted) return;
    setState(() => _locApps = locApps);
  }

  Future<void> _scanSwiftSecurity() async {
    setState(() => _busy = true);
    final updated = await SwiftBridge.evaluateSwiftSecurity();
    if (!mounted) return;
    setState(() {
      _status = updated;
      _busy = false;
    });
  }

  Future<void> _openDiagnosticsSheet() async {
    var logs = await SwiftBridge.getDiagnosticsLog();
    if (!mounted) return;
    await showModalBottomSheet<void>(
      context: context,
      isScrollControlled: true,
      backgroundColor: const Color(0xFF0F172A),
      shape: const RoundedRectangleBorder(
        borderRadius: BorderRadius.vertical(top: Radius.circular(20)),
      ),
      builder: (ctx) => StatefulBuilder(
        builder: (ctx, setSheetState) => DraggableScrollableSheet(
          initialChildSize: 0.78,
          minChildSize: 0.45,
          maxChildSize: 0.95,
          expand: false,
          builder: (_, scrollCtrl) => Column(
            children: [
              Padding(
                padding: const EdgeInsets.fromLTRB(16, 16, 12, 8),
                child: Row(
                  children: [
                    const Expanded(
                      child: Text(
                        'Diagnostics Log (Clone / Launch / Crash)',
                        style: TextStyle(fontSize: 16, fontWeight: FontWeight.w600),
                      ),
                    ),
                    IconButton(
                      tooltip: 'Refresh',
                      icon: const Icon(Icons.refresh_rounded),
                      onPressed: () async {
                        final fresh = await SwiftBridge.getDiagnosticsLog();
                        setSheetState(() => logs = fresh);
                      },
                    ),
                    IconButton(
                      tooltip: 'Copy',
                      icon: const Icon(Icons.copy_rounded),
                      onPressed: logs.isEmpty
                          ? null
                          : () async {
                              await Clipboard.setData(ClipboardData(text: logs));
                              if (!mounted) return;
                              ScaffoldMessenger.of(context).showSnackBar(
                                const SnackBar(content: Text('Diagnostics copied')),
                              );
                            },
                    ),
                    IconButton(
                      tooltip: 'Clear',
                      icon: const Icon(Icons.delete_outline_rounded),
                      onPressed: () async {
                        await SwiftBridge.clearDiagnosticsLog();
                        setSheetState(() => logs = '');
                      },
                    ),
                  ],
                ),
              ),
              const Divider(height: 1),
              Expanded(
                child: logs.trim().isEmpty
                    ? const Center(
                        child: Text(
                          'No crash or launch errors recorded yet.',
                          style: TextStyle(color: Colors.white54),
                        ),
                      )
                    : SingleChildScrollView(
                        controller: scrollCtrl,
                        padding: const EdgeInsets.all(14),
                        child: SelectableText(
                          logs,
                          style: const TextStyle(
                            fontFamily: 'monospace',
                            fontSize: 11.5,
                            color: Color(0xFFE2E8F0),
                          ),
                        ),
                      ),
              ),
            ],
          ),
        ),
      ),
    );
  }

  Future<void> _toggleGms(GmsUserStatus user) async {
    setState(() => _busy = true);
    final res = user.isInstalledGms
        ? await SwiftBridge.uninstallGms(user.userId)
        : await SwiftBridge.installGms(user.userId);
    if (!mounted) return;
    setState(() => _busy = false);
    if (res.msg.isNotEmpty) {
      ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text(res.msg)));
    }
    await _load();
  }

  Future<void> _editFakeLocation(FakeLocationApp app) async {
    final latCtrl = TextEditingController(
      text: app.latitude != 0.0 ? app.latitude.toStringAsFixed(6) : '35.681236',
    );
    final lngCtrl = TextEditingController(
      text: app.longitude != 0.0 ? app.longitude.toStringAsFixed(6) : '139.767125',
    );

    await showDialog<void>(
      context: context,
      builder: (ctx) => AlertDialog(
        title: Text('Fake Location • ${app.name}'),
        content: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            TextField(
              controller: latCtrl,
              keyboardType: const TextInputType.numberWithOptions(
                decimal: true,
                signed: true,
              ),
              decoration: const InputDecoration(labelText: 'Latitude'),
            ),
            const SizedBox(height: 8),
            TextField(
              controller: lngCtrl,
              keyboardType: const TextInputType.numberWithOptions(
                decimal: true,
                signed: true,
              ),
              decoration: const InputDecoration(labelText: 'Longitude'),
            ),
            const SizedBox(height: 12),
            OutlinedButton.icon(
              onPressed: () async {
                Navigator.pop(ctx);
                final picked = await SwiftBridge.openMapPicker(
                  app.packageName,
                  app.userId,
                  latitude: app.latitude,
                  longitude: app.longitude,
                );
                if (picked != null && mounted) {
                  ScaffoldMessenger.of(context).showSnackBar(
                    SnackBar(
                      content: Text(
                        'Location updated: ${picked['latitude']}, ${picked['longitude']}',
                      ),
                    ),
                  );
                  await _load();
                }
              },
              icon: const Icon(Icons.map_outlined),
              label: const Text('Pick on Interactive Map'),
            ),
          ],
        ),
        actions: [
          if (app.isEnabled)
            TextButton(
              onPressed: () async {
                Navigator.pop(ctx);
                await SwiftBridge.disableFakeLocation(app.packageName, app.userId);
                await _load();
              },
              child: const Text('Disable'),
            ),
          TextButton(
            onPressed: () => Navigator.pop(ctx),
            child: const Text('Cancel'),
          ),
          FilledButton(
            onPressed: () async {
              final lat = double.tryParse(latCtrl.text.trim());
              final lng = double.tryParse(lngCtrl.text.trim());
              if (lat == null || lng == null) return;
              Navigator.pop(ctx);
              await SwiftBridge.setFakeLocation(app.packageName, app.userId, lat, lng);
              await _load();
            },
            child: const Text('Apply'),
          ),
        ],
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final locItems = _locApps
        .where((a) =>
            _search.isEmpty ||
            a.name.toLowerCase().contains(_search.toLowerCase()) ||
            a.packageName.toLowerCase().contains(_search.toLowerCase()))
        .toList();

    return Scaffold(
      appBar: AppBar(
        title: const Text('Swift Core, GMS & GPS'),
        actions: [
          IconButton(
            onPressed: _load,
            icon: const Icon(Icons.refresh_rounded),
          ),
        ],
      ),
      body: Stack(
        children: [
          if (_loading)
            const Center(child: CircularProgressIndicator())
          else
            ListView(
              padding: const EdgeInsets.all(16),
              children: [
                Card(
                  child: Padding(
                    padding: const EdgeInsets.all(16),
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Row(
                          children: [
                            const Icon(Icons.shield_rounded, color: Color(0xFF38BDF8)),
                            const SizedBox(width: 8),
                            Expanded(
                              child: Text(
                                _status.identity,
                                style: Theme.of(context).textTheme.titleMedium,
                              ),
                            ),
                            Chip(
                              label: Text(_status.posture),
                              backgroundColor: _status.riskScore == 0
                                  ? const Color(0xFF064E3B)
                                  : const Color(0xFF7F1D1D),
                            ),
                          ],
                        ),
                        const SizedBox(height: 8),
                        Text(
                          'Native Swift Core: ${_status.swiftLoaded ? "Active" : "Fallback"}  •  '
                          'ABI: ${_status.abi}  •  Risk Score: ${_status.riskScore}/100  •  '
                          'TracerPid: ${_status.tracerPid}',
                          style: const TextStyle(fontSize: 12.5, color: Colors.white70),
                        ),
                        const SizedBox(height: 10),
                        FilledButton.tonalIcon(
                          onPressed: _busy ? null : _scanSwiftSecurity,
                          icon: const Icon(Icons.security_update_good_rounded),
                          label: const Text('Run Swift Security Audit'),
                        ),
                        const SizedBox(height: 8),
                        OutlinedButton.icon(
                          onPressed: _busy ? null : _openDiagnosticsSheet,
                          icon: const Icon(Icons.bug_report_outlined),
                          label: const Text('View Crash & Launch Logs'),
                        ),
                      ],
                    ),
                  ),
                ),
                const SizedBox(height: 14),
                Text('GMS Manager', style: Theme.of(context).textTheme.titleMedium),
                const SizedBox(height: 6),
                if (!_gmsSupported)
                  const Card(
                    child: Padding(
                      padding: EdgeInsets.all(14),
                      child: Text('GMS is not supported on this host build.'),
                    ),
                  )
                else
                  for (final u in _gmsUsers)
                    Card(
                      child: SwitchListTile(
                        title: Text(u.userName),
                        subtitle: Text(
                          u.isInstalledGms ? 'Google Services Installed' : 'Not Installed',
                        ),
                        value: u.isInstalledGms,
                        onChanged: _busy ? null : (_) => _toggleGms(u),
                      ),
                    ),
                const SizedBox(height: 14),
                Text('Fake Location (User $_locUserId)',
                    style: Theme.of(context).textTheme.titleMedium),
                if (_users.length > 1) ...[
                  const SizedBox(height: 6),
                  Wrap(
                    spacing: 8,
                    children: [
                      for (final u in _users)
                        ChoiceChip(
                          label: Text(u.name),
                          selected: u.id == _locUserId,
                          onSelected: (_) => _selectLocUser(u.id),
                        ),
                    ],
                  ),
                ],
                const SizedBox(height: 8),
                TextField(
                  decoration: InputDecoration(
                    hintText: 'Search apps for GPS spoof...',
                    prefixIcon: const Icon(Icons.location_searching_rounded),
                    isDense: true,
                    filled: true,
                    fillColor: const Color(0xFF151C2C),
                    border: OutlineInputBorder(
                      borderRadius: BorderRadius.circular(12),
                      borderSide: BorderSide.none,
                    ),
                  ),
                  onChanged: (v) => setState(() => _search = v.trim()),
                ),
                const SizedBox(height: 8),
                for (final app in locItems)
                  Card(
                    child: ListTile(
                      leading: const Icon(Icons.place_rounded, color: Color(0xFFFB923C)),
                      title: Text(app.name),
                      subtitle: Text(
                        app.isEnabled
                            ? '${app.latitude.toStringAsFixed(4)}, ${app.longitude.toStringAsFixed(4)}'
                            : 'Spoofing Disabled',
                        style: const TextStyle(fontSize: 12, color: Colors.white60),
                      ),
                      trailing: Icon(
                        app.isEnabled ? Icons.gps_fixed_rounded : Icons.gps_off_rounded,
                        color: app.isEnabled ? const Color(0xFF38BDF8) : Colors.white38,
                      ),
                      onTap: () => _editFakeLocation(app),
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
