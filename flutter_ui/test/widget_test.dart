import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:swift_flutter_ui/main.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();

  const channel = MethodChannel('com.swift.engine/bridge');

  final calls = <MethodCall>[];
  setUp(() {
    calls.clear();
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(channel, (call) async {
      switch (call.method) {
        case 'signInDeviceGoogle':
          calls.add(call);
          return {'success': false, 'msg': 'Sign-in cancelled.'};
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

  testWidgets('Device Google sign-in works without a sandbox and retries after cancellation', (tester) async {
    await tester.pumpWidget(const SwiftEngineApp());
    await tester.pumpAndSettle();
    await tester.tap(find.text('Accounts'));
    await tester.pumpAndSettle();
    final button = find.text('Sign in to Google');
    expect(button, findsOneWidget);
    await tester.tap(button);
    await tester.pumpAndSettle();
    expect(calls.single.arguments, isNull);
    expect(find.text('Sign-in cancelled.'), findsOneWidget);
    await tester.tap(button);
    await tester.pump();
    expect(calls, hasLength(2));
  });

  testWidgets('Limited stays separate from Android and targets only the selected sandbox', (tester) async {
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(channel, (call) async {
      if (call.method == 'getGoogleAccounts') {
        return [{'userID': 7, 'userName': 'User 7', 'hasLimited': true}];
      }
      if (call.method == 'openSandboxGoogle' || call.method == 'signInDeviceGoogle') {
        calls.add(call);
        return {'success': true};
      }
      return null;
    });
    await tester.pumpWidget(const SwiftEngineApp());
    await tester.pumpAndSettle();
    await tester.tap(find.text('Accounts'));
    await tester.pumpAndSettle();
    expect(find.text('Open Play Store'), findsNothing);
    final limited = find.text('Open microG Limited');
    await tester.ensureVisible(limited);
    await tester.pumpAndSettle();
    await tester.tap(limited);
    await tester.pumpAndSettle();
    expect(calls.single.method, 'openSandboxGoogle');
    expect(calls.single.arguments, {'userId': 7});
  });

  tearDown(() {
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(channel, null);
  });

  testWidgets('SwiftEngineApp renders navigation tabs and Sandbox mode by default', (WidgetTester tester) async {
    await tester.pumpWidget(const SwiftEngineApp());
    await tester.pumpAndSettle();
    expect(find.text('Apps'), findsOneWidget);
    expect(find.text('Accounts'), findsOneWidget);
    expect(find.text('Tools'), findsOneWidget);
    expect(find.text('Settings'), findsOneWidget);
    expect(find.text('Sandbox'), findsOneWidget);
    expect(find.text('Work Profile'), findsOneWidget);
    expect(find.text('Install App'), findsOneWidget);
  });
}
