import 'dart:typed_data';

class SandboxUser {
  final int id;
  final String name;

  const SandboxUser({required this.id, required this.name});

  factory SandboxUser.fromMap(Map<Object?, Object?> map) {
    return SandboxUser(
      id: (map['id'] as num?)?.toInt() ?? 0,
      name: (map['name'] as String?) ?? 'User 0',
    );
  }
}

class SandboxedApp {
  final String name;
  final String packageName;
  final String sourceDir;
  final bool isXpModule;
  final Uint8List? iconBytes;

  const SandboxedApp({
    required this.name,
    required this.packageName,
    required this.sourceDir,
    required this.isXpModule,
    this.iconBytes,
  });

  factory SandboxedApp.fromMap(Map<Object?, Object?> map) {
    return SandboxedApp(
      name: (map['name'] as String?) ?? '',
      packageName: (map['packageName'] as String?) ?? '',
      sourceDir: (map['sourceDir'] as String?) ?? '',
      isXpModule: (map['isXpModule'] as bool?) ?? false,
      iconBytes: map['iconBytes'] as Uint8List?,
    );
  }
}

class HostApp {
  final String name;
  final String packageName;
  final String sourceDir;
  final bool isInstall;
  final Uint8List? iconBytes;

  const HostApp({
    required this.name,
    required this.packageName,
    required this.sourceDir,
    required this.isInstall,
    this.iconBytes,
  });

  factory HostApp.fromMap(Map<Object?, Object?> map) {
    return HostApp(
      name: (map['name'] as String?) ?? '',
      packageName: (map['packageName'] as String?) ?? '',
      sourceDir: (map['sourceDir'] as String?) ?? '',
      isInstall: (map['isInstall'] as bool?) ?? false,
      iconBytes: map['iconBytes'] as Uint8List?,
    );
  }
}

class GmsUserStatus {
  final int userId;
  final String userName;
  final bool isInstalledGms;

  const GmsUserStatus({
    required this.userId,
    required this.userName,
    required this.isInstalledGms,
  });

  factory GmsUserStatus.fromMap(Map<Object?, Object?> map) {
    return GmsUserStatus(
      userId: (map['userID'] as num?)?.toInt() ?? 0,
      userName: (map['userName'] as String?) ?? '',
      isInstalledGms: (map['isInstalledGms'] as bool?) ?? false,
    );
  }
}

class GoogleAccountUser {
  final int userId;
  final String userName;
  final bool isInstalledGms;
  final List<String> accounts;
  final bool hasLimited;

  const GoogleAccountUser({
    required this.userId,
    required this.userName,
    required this.isInstalledGms,
    required this.accounts,
    required this.hasLimited,
  });

  factory GoogleAccountUser.fromMap(Map<Object?, Object?> map) {
    final raw = (map['accounts'] as List<Object?>?) ?? const [];
    return GoogleAccountUser(
      userId: (map['userID'] as num?)?.toInt() ?? 0,
      userName: (map['userName'] as String?) ?? '',
      isInstalledGms: (map['isInstalledGms'] as bool?) ?? false,
      hasLimited: map['hasLimited'] == true,
      accounts: raw.whereType<String>().toList(),
    );
  }
}

class FakeLocationApp {
  final int userId;
  final String name;
  final String packageName;
  final int pattern;
  final double latitude;
  final double longitude;
  final Uint8List? iconBytes;

  const FakeLocationApp({
    required this.userId,
    required this.name,
    required this.packageName,
    required this.pattern,
    required this.latitude,
    required this.longitude,
    this.iconBytes,
  });

  bool get isEnabled => pattern != 0;

  factory FakeLocationApp.fromMap(Map<Object?, Object?> map) {
    return FakeLocationApp(
      userId: (map['userID'] as num?)?.toInt() ?? 0,
      name: (map['name'] as String?) ?? '',
      packageName: (map['packageName'] as String?) ?? '',
      pattern: (map['pattern'] as num?)?.toInt() ?? 0,
      latitude: (map['latitude'] as num?)?.toDouble() ?? 0.0,
      longitude: (map['longitude'] as num?)?.toDouble() ?? 0.0,
      iconBytes: map['iconBytes'] as Uint8List?,
    );
  }
}

class EngineSettings {
  final bool hideRoot;
  final bool daemonEnable;
  final bool showShortcutPermissionDialog;
  final bool adBlock;
  final bool disableFlagSecure;
  final bool imguiMenuEnable;
  final bool workOverlayAutoStart;

  const EngineSettings({
    this.hideRoot = false,
    this.daemonEnable = false,
    this.showShortcutPermissionDialog = true,
    this.adBlock = false,
    this.disableFlagSecure = false,
    this.imguiMenuEnable = true,
    this.workOverlayAutoStart = true,
  });

  factory EngineSettings.fromMap(Map<Object?, Object?> map) {
    return EngineSettings(
      hideRoot: (map['hideRoot'] as bool?) ?? false,
      daemonEnable: (map['daemonEnable'] as bool?) ?? false,
      showShortcutPermissionDialog:
          (map['showShortcutPermissionDialog'] as bool?) ?? true,
      adBlock: (map['adBlock'] as bool?) ?? false,
      disableFlagSecure: (map['disableFlagSecure'] as bool?) ?? false,
      imguiMenuEnable: (map['imguiMenuEnable'] as bool?) ?? true,
      workOverlayAutoStart: (map['workOverlayAutoStart'] as bool?) ?? true,
    );
  }

  EngineSettings copyWith({
    bool? hideRoot,
    bool? daemonEnable,
    bool? showShortcutPermissionDialog,
    bool? adBlock,
    bool? disableFlagSecure,
    bool? imguiMenuEnable,
    bool? workOverlayAutoStart,
  }) {
    return EngineSettings(
      hideRoot: hideRoot ?? this.hideRoot,
      daemonEnable: daemonEnable ?? this.daemonEnable,
      showShortcutPermissionDialog:
          showShortcutPermissionDialog ?? this.showShortcutPermissionDialog,
      adBlock: adBlock ?? this.adBlock,
      disableFlagSecure: disableFlagSecure ?? this.disableFlagSecure,
      imguiMenuEnable: imguiMenuEnable ?? this.imguiMenuEnable,
      workOverlayAutoStart: workOverlayAutoStart ?? this.workOverlayAutoStart,
    );
  }
}

class WorkProfileStatus {
  final bool supported;
  final bool isInsideWorkProfile;
  final bool hasWorkProfile;
  final bool isSwiftOwnerReady;
  final String profileName;
  final bool overlayPermissionGranted;
  final bool overlayRunning;
  final bool overlayAutoStart;

  const WorkProfileStatus({
    this.supported = false,
    this.isInsideWorkProfile = false,
    this.hasWorkProfile = false,
    this.isSwiftOwnerReady = false,
    this.profileName = 'Swift Work Space',
    this.overlayPermissionGranted = false,
    this.overlayRunning = false,
    this.overlayAutoStart = true,
  });

  factory WorkProfileStatus.fromMap(Map<Object?, Object?> map) {
    return WorkProfileStatus(
      supported: (map['supported'] as bool?) ?? false,
      isInsideWorkProfile: (map['isInsideWorkProfile'] as bool?) ?? false,
      hasWorkProfile: (map['hasWorkProfile'] as bool?) ?? false,
      isSwiftOwnerReady: (map['isSwiftOwnerReady'] as bool?) ?? false,
      profileName: (map['profileName'] as String?) ?? 'Swift Work Space',
      overlayPermissionGranted: (map['overlayPermissionGranted'] as bool?) ?? false,
      overlayRunning: (map['overlayRunning'] as bool?) ?? false,
      overlayAutoStart: (map['overlayAutoStart'] as bool?) ?? true,
    );
  }
}

class WorkProfileApp {
  final String name;
  final String packageName;
  final bool isFrozen;
  final bool isSystem;
  final Uint8List? iconBytes;

  const WorkProfileApp({
    required this.name,
    required this.packageName,
    required this.isFrozen,
    required this.isSystem,
    this.iconBytes,
  });

  factory WorkProfileApp.fromMap(Map<Object?, Object?> map) {
    return WorkProfileApp(
      name: (map['name'] as String?) ?? '',
      packageName: (map['packageName'] as String?) ?? '',
      isFrozen: (map['isFrozen'] as bool?) ?? false,
      isSystem: (map['isSystem'] as bool?) ?? false,
      iconBytes: map['iconBytes'] as Uint8List?,
    );
  }
}

class SwiftEngineStatus {
  final String engine;
  final String identity;
  final String posture;
  final String abi;
  final bool swiftLoaded;
  final bool booted;
  final bool releaseHardened;
  final bool menuEnabled;
  final int riskScore;
  final int threatFlags;
  final int tracerPid;
  final String activePackage;

  const SwiftEngineStatus({
    this.engine = 'SwiftEngine',
    this.identity = 'SwiftEngine',
    this.posture = 'UNKNOWN',
    this.abi = 'arm64-v8a',
    this.swiftLoaded = false,
    this.booted = false,
    this.releaseHardened = false,
    this.menuEnabled = true,
    this.riskScore = 0,
    this.threatFlags = 0,
    this.tracerPid = 0,
    this.activePackage = '',
  });

  factory SwiftEngineStatus.fromMap(Map<Object?, Object?> map) {
    return SwiftEngineStatus(
      engine: (map['engine'] as String?) ?? 'SwiftEngine',
      identity: (map['identity'] as String?) ?? 'SwiftEngine',
      posture: (map['posture'] as String?) ?? 'UNKNOWN',
      abi: (map['abi'] as String?) ?? 'unknown',
      swiftLoaded: (map['swiftLoaded'] as bool?) ?? false,
      booted: (map['booted'] as bool?) ?? false,
      releaseHardened: (map['releaseHardened'] as bool?) ?? false,
      menuEnabled: (map['menuEnabled'] as bool?) ?? true,
      riskScore: (map['riskScore'] as num?)?.toInt() ?? 0,
      threatFlags: (map['threatFlags'] as num?)?.toInt() ?? 0,
      tracerPid: (map['tracerPid'] as num?)?.toInt() ?? 0,
      activePackage: (map['activePackage'] as String?) ?? '',
    );
  }
}
