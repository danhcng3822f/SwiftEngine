import CSwiftPlatform

public final class SwiftEngineRuntime: @unchecked Sendable {
    public static let shared = SwiftEngineRuntime()
    public static let identityString = "SwiftEngine/6.3-Core"

    private let lock: OpaquePointer?
    private let inspector = SecurityInspector()
    private let policy = PolicyEngine()

    private var hostPackage: String = "top.niunaijun.blackbox"
    private var releaseHardened: Bool = false
    private var booted: Bool = false
    private var overlay = OverlayTelemetrySnapshot()
    private var security = EngineSecuritySummary()

    private init() {
        lock = se_mutex_create()
    }

    deinit {
        if let lock {
            se_mutex_destroy(lock)
        }
    }

    private func withLock<T>(_ body: () -> T) -> T {
        se_mutex_lock(lock)
        defer { se_mutex_unlock(lock) }
        return body()
    }

    public func boot(hostPackage: String, releaseMode: Bool) {
        let summary = inspector.evaluate(releaseHardened: releaseMode, deepScan: false)
        withLock {
            if !hostPackage.isEmpty {
                self.hostPackage = hostPackage
            }
            self.releaseHardened = releaseMode
            self.booted = true
            self.security = summary
        }
        se_log_info("Booted \(Self.identityString) pid=\(se_get_pid()) release=\(releaseMode)")
    }

    public func evaluateSecurity(deepScan: Bool) -> Int32 {
        let isRelease = withLock { releaseHardened }
        let summary = inspector.evaluate(releaseHardened: isRelease, deepScan: deepScan)
        withLock {
            security = summary
        }
        return summary.riskScore
    }

    public func checkPackagePolicy(_ packageName: String) -> Int32 {
        return policy.classifyPackage(packageName)
    }

    public func setMenuEnabled(_ enabled: Bool) {
        withLock {
            overlay.menuEnabled = enabled
            overlay.updatedAtMs = se_monotonic_ms()
        }
    }

    public func isMenuEnabled() -> Bool {
        return withLock { overlay.menuEnabled }
    }

    public func syncOverlayState(
        packageName: String,
        overlayVisible: Bool,
        hookRendered: Bool,
        fallbackActive: Bool,
        matchActive: Bool,
        targetLoaded: Bool,
        surfaceWidth: Int32,
        surfaceHeight: Int32
    ) {
        let now = se_monotonic_ms()
        withLock {
            if !packageName.isEmpty {
                overlay.activePackage = packageName
            }
            overlay.overlayVisible = overlayVisible
            overlay.hookRendered = hookRendered
            overlay.fallbackActive = fallbackActive
            overlay.matchActive = matchActive
            overlay.targetLoaded = targetLoaded
            overlay.surfaceWidth = surfaceWidth
            overlay.surfaceHeight = surfaceHeight
            overlay.updatedAtMs = now
        }
    }

    public func deriveSessionToken(seed: String) -> UInt64 {
        let pkg = withLock { hostPackage }
        return CryptoShield.deriveSessionToken(seed: seed, hostPackage: pkg, pid: se_get_pid())
    }

    public func exportStatusJson() -> String {
        return withLock {
            let pkgEsc = policy.sanitizeJsonString(overlay.activePackage)
            let hostEsc = policy.sanitizeJsonString(hostPackage)
            let idEsc = policy.sanitizeJsonString(Self.identityString)
            let postureEsc = security.posture.label
            return "{"
                + "\"engine\":\"\(idEsc)\","
                + "\"booted\":\(booted),"
                + "\"pid\":\(se_get_pid()),"
                + "\"hostPackage\":\"\(hostEsc)\","
                + "\"releaseHardened\":\(releaseHardened),"
                + "\"riskScore\":\(security.riskScore),"
                + "\"threatFlags\":\(security.threatMask.rawValue),"
                + "\"tracerPid\":\(security.tracerPid),"
                + "\"posture\":\"\(postureEsc)\","
                + "\"menuEnabled\":\(overlay.menuEnabled),"
                + "\"activePackage\":\"\(pkgEsc)\","
                + "\"overlayVisible\":\(overlay.overlayVisible),"
                + "\"hookRendered\":\(overlay.hookRendered),"
                + "\"fallbackActive\":\(overlay.fallbackActive),"
                + "\"matchActive\":\(overlay.matchActive),"
                + "\"targetLoaded\":\(overlay.targetLoaded),"
                + "\"surfaceWidth\":\(overlay.surfaceWidth),"
                + "\"surfaceHeight\":\(overlay.surfaceHeight)"
                + "}"
        }
    }
}
