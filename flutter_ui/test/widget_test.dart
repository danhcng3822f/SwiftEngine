import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:swift_flutter_ui/main.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();

  const channel = MethodChannel('com.swift.engine/bridge');

  setUp(() {
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(channel, (call) async {
      switch (call.method) {
        case 'checkStoragePermission':
          return true;
        case 'getUsers':
          return [
            {'id': 0, 'name': 'User 0'}
          ];
        case 'getVmApps':
        case 'getHostApps':
        case 'getGoogleAccounts':
        case 'getFakeLocationApps':
        case 'getWorkProfileApps':
        case 'getWorkHostApps':
          return [];
        case 'getWorkProfileStatus':
          return {
            'supported': true,
            'isInsideWorkProfile': false,
            'hasWorkProfile': false,
            'isSwiftOwnerReady': false,
            'profileName': 'Swift Work Space',
            'overlayPermissionGranted': false,
            'overlayRunning': false,
            'overlayAutoStart': true,
          };
        case 'installApk':
          return {'success': true, 'msg': 'Installed', 'showDialog': false};
        case 'getGmsUsers':
          return {'supported': true, 'users': []};
        case 'getSettings':
          return {
            'hideRoot': false,
            'daemonEnable': false,
            'showShortcutPermissionDialog': true,
            'adBlock': false,
            'disableFlagSecure': false,
            'imguiMenuEnable': true,
            'workOverlayAutoStart': true,
          };
        case 'getSwiftEngineStatus':
          return {
            'engine': 'SwiftEngine/6.3-Core',
            'identity': 'SwiftEngine/6.3-Core',
            'swiftLoaded': true,
            'riskScore': 0,
            'posture': 'HARDENED',
          };
      }
      return null;
    });
  });

  tearDown(() {
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(channel, null);
  });

  testWidgets('SwiftEngineApp renders navigation tabs and Work Profile setup', (WidgetTester tester) async {
    await tester.pumpWidget(const SwiftEngineApp());
    await tester.pumpAndSettle();
    expect(find.text('Apps'), findsOneWidget);
    expect(find.text('Accounts'), findsOneWidget);
    expect(find.text('Tools'), findsOneWidget);
    expect(find.text('Settings'), findsOneWidget);
    expect(find.text('Work Profile'), findsOneWidget);
    expect(find.text('Sandbox'), findsOneWidget);
    expect(find.text('Create Swift Work Profile'), findsOneWidget);
  });
}
