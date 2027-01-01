import 'package:flutter/material.dart';
import '../bridge/swift_bridge.dart';
import '../models/swift_models.dart';

class AccountsScreen extends StatefulWidget {
  final VoidCallback onOpenGmsTab;

  const AccountsScreen({super.key, required this.onOpenGmsTab});

  @override
  State<AccountsScreen> createState() => _AccountsScreenState();
}

class _AccountsScreenState extends State<AccountsScreen>
    with WidgetsBindingObserver {
  WorkProfileStatus _workStatus = const WorkProfileStatus();
  List<GoogleAccountUser> _users = const [];
  bool _loading = false;
  bool _loadFailed = false;
  bool _busy = false;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    _load();
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    super.dispose();
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state == AppLifecycleState.resumed) {
      _load();
    }
  }

  Future<void> _load() async {
    if (!mounted || _loading) return;
    setState(() {
      _loading = true;
      _loadFailed = false;
    });
    try {
      final users = await SwiftBridge.getGoogleAccounts();
      if (mounted) setState(() => _users = users);
      final workStatus = await SwiftBridge.getWorkProfileStatus();
      if (mounted) setState(() => _workStatus = workStatus);
    } on Exception {
      if (mounted) setState(() => _loadFailed = true);
    } finally {
      if (mounted) setState(() => _loading = false);
    }
  }

  Future<void> _runAction(Future<ActionResult> Function() fn) async {
    if (_busy) return;
    setState(() => _busy = true);
    final ActionResult res;
    try {
      res = await fn();
    } on Exception {
      if (mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          const SnackBar(
              content: Text('Could not open this action. Try again.')),
        );
      }
      return;
    } finally {
      if (mounted) setState(() => _busy = false);
    }
    if (!mounted) return;
    if (res.msg.isNotEmpty) {
      if (res.showDialog) {
        await showDialog<void>(
          context: context,
          builder: (ctx) => AlertDialog(
            title: const Text('Google Account'),
            content: Text(res.msg),
            actions: [
              TextButton(
                onPressed: () => Navigator.pop(ctx),
                child: const Text('OK'),
              ),
            ],
          ),
        );
      } else {
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(content: Text(res.msg)),
        );
      }
    }
    await _load();
  }

  Future<void> _confirmRemove(int userId, String email) async {
    final yes = await showDialog<bool>(
      context: context,
      builder: (ctx) => AlertDialog(
        title: const Text('Remove Google Account'),
        content: Text('Remove $email from User $userId?'),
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
    if (yes == true) {
      await _runAction(() => SwiftBridge.removeGoogleAccount(userId, email));
    }
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(
        title: const Text('Google Accounts & Play Games'),
        actions: [
          IconButton(
            tooltip: 'Refresh accounts',
            onPressed: _loading || _busy ? null : _load,
            icon: const Icon(Icons.refresh_rounded),
          ),
        ],
      ),
      body: ListView(
        padding: const EdgeInsets.all(16),
        children: [
          Card(
            margin: const EdgeInsets.only(bottom: 14),
            child: Padding(
              padding: const EdgeInsets.all(16),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  Text('This device',
                      style: Theme.of(context).textTheme.titleMedium),
                  const SizedBox(height: 6),
                  const Text(
                      'Choose an existing Google account or add a new one on Android. Sandbox apps and games sign in separately.'),
                  const SizedBox(height: 12),
                  FilledButton.icon(
                    style:
                        FilledButton.styleFrom(minimumSize: const Size(48, 48)),
                    onPressed: _busy
                        ? null
                        : () => _runAction(SwiftBridge.signInDeviceGoogle),
                    icon: const Icon(Icons.login_rounded),
                    label: const Text('Sign in to Google'),
                  ),
                ],
              ),
            ),
          ),
          if (_busy || _loading) const LinearProgressIndicator(),
          if (_loadFailed)
            const Text('Could not load all profiles. Tap refresh to retry.'),
          for (final user in _users)
            Card(
              margin: const EdgeInsets.only(bottom: 14),
              child: Padding(
                padding: const EdgeInsets.all(16),
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Row(
                      children: [
                        Expanded(
                          child: Text(
                            'Sandbox • ${user.userName}',
                            style: Theme.of(context).textTheme.titleMedium,
                          ),
                        ),
                        Chip(
                          label: Text(
                            user.isInstalledGms
                                ? 'GMS'
                                : user.hasLimited
                                    ? 'microG Limited'
                                    : 'No GMS',
                          ),
                          backgroundColor: user.isInstalledGms
                              ? const Color(0xFF064E3B)
                              : const Color(0xFF451A03),
                        ),
                      ],
                    ),
                    const SizedBox(height: 10),
                    if (user.accounts.isEmpty)
                      Text(
                        user.hasLimited && !user.isInstalledGms
                            ? 'Experimental. Only apps built for microG Limited can use it.'
                            : 'No Google accounts in this sandbox.',
                        style: const TextStyle(color: Colors.white60),
                      )
                    else
                      for (final email in user.accounts)
                        ListTile(
                          contentPadding: EdgeInsets.zero,
                          leading: const Icon(
                            Icons.account_circle_outlined,
                            color: Color(0xFF38BDF8),
                          ),
                          title: Text(email),
                          trailing: IconButton(
                            icon: const Icon(
                              Icons.delete_outline,
                              color: Colors.redAccent,
                            ),
                            tooltip: 'Remove from sandbox',
                            onPressed: _busy
                                ? null
                                : () => _confirmRemove(user.userId, email),
                          ),
                        ),
                    const SizedBox(height: 12),
                    if (user.isInstalledGms || user.hasLimited)
                      Wrap(
                        spacing: 10,
                        runSpacing: 8,
                        children: [
                          FilledButton.icon(
                            onPressed: _busy
                                ? null
                                : () => _runAction(
                                      () => SwiftBridge.openSandboxGoogle(
                                        user.userId,
                                      ),
                                    ),
                            icon: const Icon(Icons.person_add_alt_1_rounded),
                            label: Text(user.isInstalledGms
                                ? 'Open Play Store'
                                : 'Open microG Limited'),
                          ),
                          if (user.isInstalledGms)
                            FilledButton.tonalIcon(
                              onPressed: _busy
                                  ? null
                                  : () => _runAction(
                                        () => SwiftBridge.openPlayGames(
                                          user.userId,
                                        ),
                                      ),
                              icon: const Icon(Icons.sports_esports_rounded),
                              label: const Text('Open Play Games'),
                            ),
                        ],
                      )
                    else
                      OutlinedButton.icon(
                        onPressed: _busy ? null : widget.onOpenGmsTab,
                        icon: const Icon(Icons.extension_rounded),
                        label: const Text('Open GMS Manager'),
                      ),
                  ],
                ),
              ),
            ),
          if (_workStatus.supported)
            Card(
              margin: const EdgeInsets.only(bottom: 14),
              child: Padding(
                padding: const EdgeInsets.all(16),
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Row(
                      children: [
                        const Icon(
                          Icons.work_rounded,
                          color: Color(0xFF38BDF8),
                        ),
                        const SizedBox(width: 8),
                        Expanded(
                          child: Text(
                            'Work Profile (OS Native)',
                            style: Theme.of(context).textTheme.titleMedium,
                          ),
                        ),
                        Chip(
                          label: Text(
                            _workStatus.hasWorkProfile
                                ? 'Native GMS'
                                : 'Not Created',
                          ),
                          backgroundColor: _workStatus.hasWorkProfile
                              ? const Color(0xFF064E3B)
                              : const Color(0xFF451A03),
                        ),
                      ],
                    ),
                    const SizedBox(height: 8),
                    Text(
                      _workStatus.hasWorkProfile
                          ? 'Sign in directly to Google Play & Play Games inside your isolated Work Profile.'
                          : 'Create a Work Profile in the Apps tab to use native Google Accounts & Play Games.',
                      style: const TextStyle(color: Colors.white60),
                    ),
                    const SizedBox(height: 12),
                    if (_workStatus.hasWorkProfile)
                      Wrap(
                        spacing: 10,
                        runSpacing: 8,
                        children: [
                          FilledButton.icon(
                            onPressed: _busy
                                ? null
                                : () => _runAction(
                                      SwiftBridge.addWorkGoogleAccount,
                                    ),
                            icon: const Icon(Icons.person_add_alt_1_rounded),
                            label: const Text('Add Work Google'),
                          ),
                          FilledButton.tonalIcon(
                            onPressed: _busy
                                ? null
                                : () => _runAction(
                                      SwiftBridge.openWorkPlayGames,
                                    ),
                            icon: const Icon(Icons.sports_esports_rounded),
                            label: const Text('Work Play Games'),
                          ),
                          OutlinedButton.icon(
                            onPressed: _busy
                                ? null
                                : () => _runAction(
                                      () => SwiftBridge.openWorkPlayStore(),
                                    ),
                            icon: const Icon(Icons.shop_rounded),
                            label: const Text('Work Play Store'),
                          ),
                          OutlinedButton.icon(
                            onPressed: _busy
                                ? null
                                : () => _runAction(
                                      SwiftBridge.enableWorkGms,
                                    ),
                            icon: const Icon(Icons.sync_rounded),
                            label: const Text('Enable Google Apps'),
                          ),
                        ],
                      )
                    else
                      FilledButton.icon(
                        onPressed: _busy
                            ? null
                            : () => _runAction(
                                  SwiftBridge.provisionWorkProfile,
                                ),
                        icon: const Icon(Icons.work_outline_rounded),
                        label: const Text('Create Work Profile'),
                      ),
                  ],
                ),
              ),
            ),
        ],
      ),
    );
  }
}
