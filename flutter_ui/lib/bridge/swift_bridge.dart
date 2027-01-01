import 'package:flutter/services.dart';
import '../models/swift_models.dart';

class ActionResult {
  final bool success;
  final String msg;
  final bool showDialog;

  const ActionResult({
    required this.success,
    required this.msg,
    this.showDialog = false,
  });

  factory ActionResult.fromMap(Map<Object?, Object?> map) {
    return ActionResult(
      success: (map['success'] as bool?) ?? false,
      msg: (map['msg'] as String?) ?? '',
      showDialog: (map['showDialog'] as bool?) ?? false,
    );
  }
}

class SwiftBridge {
  SwiftBridge._();

  static const MethodChannel _channel = MethodChannel('com.swift.engine/bridge');

  static Future<List<SandboxUser>> getUsers() async {
    final list = await _channel.invokeListMethod<Object?>('getUsers') ?? const [];
    return list
        .whereType<Map<Object?, Object?>>()
        .map(SandboxUser.fromMap)
        .toList();
  }

  static Future<SandboxUser?> createUser({int? userId}) async {
    final res = await _channel.invokeMapMethod<Object?, Object?>(
      'createUser',
      userId != null ? {'userId': userId} : null,
    );
    return res != null ? SandboxUser.fromMap(res) : null;
  }

  static Future<bool> deleteUser(int userId) async {
    return (await _channel.invokeMethod<bool>('deleteUser', {'userId': userId})) ?? false;
  }

  static Future<bool> setUserRemark(int userId, String remark) async {
    return (await _channel.invokeMethod<bool>('setUserRemark', {
          'userId': userId,
          'remark': remark,
        })) ??
        false;
  }

  static Future<List<SandboxedApp>> getVmApps(int userId) async {
    final list =
        await _channel.invokeListMethod<Object?>('getVmApps', {'userId': userId}) ??
            const [];
    return list
        .whereType<Map<Object?, Object?>>()
        .map(SandboxedApp.fromMap)
        .toList();
  }

  static Future<List<HostApp>> getHostApps(
    int userId, {
    bool forceRefresh = false,
  }) async {
    final list = await _channel.invokeListMethod<Object?>(
          'getHostApps',
          {'userId': userId, 'forceRefresh': forceRefresh},
        ) ??
        const [];
    return list
        .whereType<Map<Object?, Object?>>()
        .map(HostApp.fromMap)
        .toList();
  }

  static Future<bool> launchApk(String packageName, int userId) async {
    return (await _channel.invokeMethod<bool>('launchApk', {
          'packageName': packageName,
          'userId': userId,
        })) ??
        false;
  }

  static Future<ActionResult> launchApkDetailed(
    String packageName,
    int userId,
  ) async {
    final map = await _channel.invokeMapMethod<Object?, Object?>(
          'launchApkDetailed',
          {
            'packageName': packageName,
            'userId': userId,
          },
        ) ??
        const {};
    return ActionResult.fromMap(map);
  }

  static Future<String?> pickApkFile() async {
    return _channel.invokeMethod<String>('pickApkFile');
  }

  static Future<ActionResult> installApk(String source, int userId) async {
    final raw = await _channel.invokeMethod<Object?>('installApk', {
      'source': source,
      'userId': userId,
    });
    if (raw is Map<Object?, Object?>) {
      return ActionResult.fromMap(raw);
    }
    final msg = (raw as String?) ?? 'Unknown error';
    return ActionResult(success: false, msg: msg, showDialog: true);
  }

  static Future<String> uninstallApk(String packageName, int userId) async {
    return (await _channel.invokeMethod<String>('uninstallApk', {
          'packageName': packageName,
          'userId': userId,
        })) ??
        '';
  }

  static Future<String> clearApkData(String packageName, int userId) async {
    return (await _channel.invokeMethod<String>('clearApkData', {
          'packageName': packageName,
          'userId': userId,
        })) ??
        '';
  }

  static Future<bool> stopApk(String packageName, int userId) async {
    return (await _channel.invokeMethod<bool>('stopApk', {
          'packageName': packageName,
          'userId': userId,
        })) ??
        false;
  }

  static Future<bool> createShortcut(
    String packageName,
    String label,
    int userId,
  ) async {
    return (await _channel.invokeMethod<bool>('createShortcut', {
          'packageName': packageName,
          'label': label,
          'userId': userId,
        })) ??
        false;
  }

  static Future<({bool supported, List<GmsUserStatus> users})> getGmsUsers() async {
    final map =
        await _channel.invokeMapMethod<Object?, Object?>('getGmsUsers') ?? const {};
    final supported = (map['supported'] as bool?) ?? false;
    final raw = (map['users'] as List<Object?>?) ?? const [];
    return (
      supported: supported,
      users: raw.whereType<Map<Object?, Object?>>().map(GmsUserStatus.fromMap).toList(),
    );
  }

  static Future<ActionResult> installGms(int userId) async {
    final map = await _channel.invokeMapMethod<Object?, Object?>(
          'installGms',
          {'userId': userId},
        ) ??
        const {};
    return ActionResult.fromMap(map);
  }

  static Future<ActionResult> uninstallGms(int userId) async {
    final map = await _channel.invokeMapMethod<Object?, Object?>(
          'uninstallGms',
          {'userId': userId},
        ) ??
        const {};
    return ActionResult.fromMap(map);
  }

  static Future<List<GoogleAccountUser>> getGoogleAccounts() async {
    final list = await _channel.invokeListMethod<Object?>('getGoogleAccounts') ?? const [];
    return list
        .whereType<Map<Object?, Object?>>()
        .map(GoogleAccountUser.fromMap)
        .toList();
  }

  static Future<ActionResult> signInDeviceGoogle() async {
    final map = await _channel.invokeMapMethod<Object?, Object?>('signInDeviceGoogle');
    return ActionResult.fromMap(map ?? const {});
  }

  static Future<ActionResult> openSandboxGoogle(int userId) async {
    final map = await _channel.invokeMapMethod<Object?, Object?>(
          'openSandboxGoogle',
          {'userId': userId},
        ) ??
        const {};
    return ActionResult.fromMap(map);
  }

  static Future<ActionResult> openPlayGames(int userId) async {
    final map = await _channel.invokeMapMethod<Object?, Object?>(
          'openPlayGames',
          {'userId': userId},
        ) ??
        const {};
    return ActionResult.fromMap(map);
  }

  static Future<ActionResult> removeGoogleAccount(int userId, String accountName) async {
    final map = await _channel.invokeMapMethod<Object?, Object?>(
          'removeGoogleAccount',
          {'userId': userId, 'accountName': accountName},
        ) ??
        const {};
    return ActionResult.fromMap(map);
  }

  static Future<List<FakeLocationApp>> getFakeLocationApps(int userId) async {
    final list = await _channel.invokeListMethod<Object?>(
          'getFakeLocationApps',
          {'userId': userId},
        ) ??
        const [];
    return list
        .whereType<Map<Object?, Object?>>()
        .map(FakeLocationApp.fromMap)
        .toList();
  }

  static Future<Map<Object?, Object?>?> openMapPicker(
    String packageName,
    int userId, {
    double? latitude,
    double? longitude,
  }) async {
    return _channel.invokeMapMethod<Object?, Object?>('openMapPicker', {
      'packageName': packageName,
      'userId': userId,
      'latitude': latitude,
      'longitude': longitude,
    });
  }

  static Future<bool> setFakeLocation(
    String packageName,
    int userId,
    double latitude,
    double longitude,
  ) async {
    return (await _channel.invokeMethod<bool>('setFakeLocation', {
          'packageName': packageName,
          'userId': userId,
          'latitude': latitude,
          'longitude': longitude,
        })) ??
        false;
  }

  static Future<bool> disableFakeLocation(String packageName, int userId) async {
    return (await _channel.invokeMethod<bool>('disableFakeLocation', {
          'packageName': packageName,
          'userId': userId,
        })) ??
        false;
  }

  static Future<EngineSettings> getSettings() async {
    final map =
        await _channel.invokeMapMethod<Object?, Object?>('getSettings') ?? const {};
    return EngineSettings.fromMap(map);
  }

  static Future<bool> setSetting(String key, bool value) async {
    return (await _channel.invokeMethod<bool>('setSetting', {
          'key': key,
          'value': value,
        })) ??
        false;
  }

  static Future<SwiftEngineStatus> getSwiftEngineStatus() async {
    final map =
        await _channel.invokeMapMethod<Object?, Object?>('getSwiftEngineStatus') ??
            const {};
    return SwiftEngineStatus.fromMap(map);
  }

  static Future<SwiftEngineStatus> evaluateSwiftSecurity() async {
    final map =
        await _channel.invokeMapMethod<Object?, Object?>('evaluateSwiftSecurity') ??
            const {};
    return SwiftEngineStatus.fromMap(map);
  }

  static Future<bool> checkStoragePermission() async {
    return (await _channel.invokeMethod<bool>('checkStoragePermission')) ?? false;
  }

  static Future<bool> requestStoragePermission() async {
    return (await _channel.invokeMethod<bool>('requestStoragePermission')) ?? false;
  }

  static Future<String> getDiagnosticsLog() async {
    return (await _channel.invokeMethod<String>('getDiagnosticsLog')) ?? '';
  }

  static Future<bool> clearDiagnosticsLog() async {
    return (await _channel.invokeMethod<bool>('clearDiagnosticsLog')) ?? false;
  }

  // Android Work Profile (Managed Profile) & Floating ImGui Overlay

  static Future<WorkProfileStatus> getWorkProfileStatus() async {
    final map =
        await _channel.invokeMapMethod<Object?, Object?>('getWorkProfileStatus') ??
            const {};
    return WorkProfileStatus.fromMap(map);
  }

  static Future<ActionResult> provisionWorkProfile() async {
    final map =
        await _channel.invokeMapMethod<Object?, Object?>('provisionWorkProfile') ??
            const {};
    return ActionResult.fromMap(map);
  }

  static Future<List<WorkProfileApp>> getWorkProfileApps() async {
    final list =
        await _channel.invokeListMethod<Object?>('getWorkProfileApps') ??
            const [];
    return list
        .whereType<Map<Object?, Object?>>()
        .map(WorkProfileApp.fromMap)
        .toList();
  }

  static Future<List<HostApp>> getWorkHostApps() async {
    final list =
        await _channel.invokeListMethod<Object?>('getWorkHostApps') ??
            const [];
    return list
        .whereType<Map<Object?, Object?>>()
        .map(HostApp.fromMap)
        .toList();
  }

  static Future<ActionResult> syncWorkProfileApps() async {
    final map =
        await _channel.invokeMapMethod<Object?, Object?>('syncWorkProfileApps') ??
            const {};
    return ActionResult.fromMap(map);
  }

  static Future<ActionResult> cloneAppToWorkProfile(String packageName) async {
    final map = await _channel.invokeMapMethod<Object?, Object?>(
          'cloneAppToWorkProfile',
          {'packageName': packageName},
        ) ??
        const {};
    return ActionResult.fromMap(map);
  }

  static Future<ActionResult> installApkToWorkProfile(String source) async {
    final map = await _channel.invokeMapMethod<Object?, Object?>(
          'installApkToWorkProfile',
          {'source': source},
        ) ??
        const {};
    return ActionResult.fromMap(map);
  }

  static Future<ActionResult> launchWorkProfileApp(String packageName) async {
    final map = await _channel.invokeMapMethod<Object?, Object?>(
          'launchWorkProfileApp',
          {'packageName': packageName},
        ) ??
        const {};
    return ActionResult.fromMap(map);
  }

  static Future<ActionResult> uninstallWorkProfileApp(String packageName) async {
    final map = await _channel.invokeMapMethod<Object?, Object?>(
          'uninstallWorkProfileApp',
          {'packageName': packageName},
        ) ??
        const {};
    return ActionResult.fromMap(map);
  }

  static Future<ActionResult> setWorkProfileAppFrozen(
    String packageName,
    bool freeze,
  ) async {
    final map = await _channel.invokeMapMethod<Object?, Object?>(
          'setWorkProfileAppFrozen',
          {'packageName': packageName, 'freeze': freeze},
        ) ??
        const {};
    return ActionResult.fromMap(map);
  }

  static Future<ActionResult> openWorkPlayStore({String packageName = ''}) async {
    final map = await _channel.invokeMapMethod<Object?, Object?>(
          'openWorkPlayStore',
          {'packageName': packageName},
        ) ??
        const {};
    return ActionResult.fromMap(map);
  }

  static Future<ActionResult> addWorkGoogleAccount() async {
    final map =
        await _channel.invokeMapMethod<Object?, Object?>('addWorkGoogleAccount') ??
            const {};
    return ActionResult.fromMap(map);
  }

  static Future<ActionResult> openWorkPlayGames() async {
    final map =
        await _channel.invokeMapMethod<Object?, Object?>('openWorkPlayGames') ??
            const {};
    return ActionResult.fromMap(map);
  }

  static Future<ActionResult> enableWorkGms() async {
    final map =
        await _channel.invokeMapMethod<Object?, Object?>('enableWorkGms') ??
            const {};
    return ActionResult.fromMap(map);
  }

  static Future<ActionResult> repairWorkProfile() async {
    final map =
        await _channel.invokeMapMethod<Object?, Object?>('repairWorkProfile') ??
            const {};
    return ActionResult.fromMap(map);
  }

  static Future<ActionResult> deleteWorkProfile() async {
    final map =
        await _channel.invokeMapMethod<Object?, Object?>('deleteWorkProfile') ??
            const {};
    return ActionResult.fromMap(map);
  }

  static Future<bool> requestOverlayPermission() async {
    return (await _channel.invokeMethod<bool>('requestOverlayPermission')) ??
        false;
  }

  static Future<bool> setFloatingOverlayActive(
    bool active, {
    String packageName = '',
  }) async {
    return (await _channel.invokeMethod<bool>(
          'setFloatingOverlayActive',
          {'active': active, 'packageName': packageName},
        )) ??
        false;
  }
}
