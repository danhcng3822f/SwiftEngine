import CSwiftPlatform

private func stringFromC(_ ptr: UnsafePointer<CChar>?) -> String {
    guard let ptr else { return "" }
    return String(cString: ptr)
}

@discardableResult
private func writeCString(_ value: String, to outBuf: UnsafeMutablePointer<CChar>?, capacity: Int32) -> Int32 {
    guard let outBuf, capacity > 0 else { return 0 }
    let maxCopy = Int(capacity) - 1
    let utf8 = Array(value.utf8)
    let count = min(utf8.count, maxCopy)
    for i in 0..<count {
        outBuf[i] = CChar(bitPattern: utf8[i])
    }
    outBuf[count] = 0
    return Int32(count)
}

@_cdecl("swift_engine_boot")
public func swift_engine_boot(_ hostPackage: UnsafePointer<CChar>?, _ releaseMode: Bool) {
    SwiftEngineRuntime.shared.boot(hostPackage: stringFromC(hostPackage), releaseMode: releaseMode)
}

@_cdecl("swift_engine_evaluate_security")
public func swift_engine_evaluate_security(_ deepScan: Bool) -> Int32 {
    return SwiftEngineRuntime.shared.evaluateSecurity(deepScan: deepScan)
}

@_cdecl("swift_engine_check_package_policy")
public func swift_engine_check_package_policy(_ packageName: UnsafePointer<CChar>?) -> Int32 {
    return SwiftEngineRuntime.shared.checkPackagePolicy(stringFromC(packageName))
}

@_cdecl("swift_engine_set_menu_enabled")
public func swift_engine_set_menu_enabled(_ enabled: Bool) {
    SwiftEngineRuntime.shared.setMenuEnabled(enabled)
}

@_cdecl("swift_engine_is_menu_enabled")
public func swift_engine_is_menu_enabled() -> Bool {
    return SwiftEngineRuntime.shared.isMenuEnabled()
}

@_cdecl("swift_engine_sync_overlay_state")
public func swift_engine_sync_overlay_state(
    _ packageName: UnsafePointer<CChar>?,
    _ overlayVisible: Bool,
    _ hookRendered: Bool,
    _ fallbackActive: Bool,
    _ matchActive: Bool,
    _ targetLoaded: Bool,
    _ surfaceWidth: Int32,
    _ surfaceHeight: Int32
) {
    SwiftEngineRuntime.shared.syncOverlayState(
        packageName: stringFromC(packageName),
        overlayVisible: overlayVisible,
        hookRendered: hookRendered,
        fallbackActive: fallbackActive,
        matchActive: matchActive,
        targetLoaded: targetLoaded,
        surfaceWidth: surfaceWidth,
        surfaceHeight: surfaceHeight
    )
}

@_cdecl("swift_engine_export_status_json")
public func swift_engine_export_status_json(
    _ outBuf: UnsafeMutablePointer<CChar>?,
    _ outCap: Int32
) -> Int32 {
    let json = SwiftEngineRuntime.shared.exportStatusJson()
    return writeCString(json, to: outBuf, capacity: outCap)
}

@_cdecl("swift_engine_get_identity")
public func swift_engine_get_identity(
    _ outBuf: UnsafeMutablePointer<CChar>?,
    _ outCap: Int32
) -> Int32 {
    return writeCString(SwiftEngineRuntime.identityString, to: outBuf, capacity: outCap)
}

@_cdecl("swift_engine_derive_session_token")
public func swift_engine_derive_session_token(_ seed: UnsafePointer<CChar>?) -> UInt64 {
    return SwiftEngineRuntime.shared.deriveSessionToken(seed: stringFromC(seed))
}
