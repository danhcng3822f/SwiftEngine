public enum SecurityPosture: Int32, Sendable {
    case hardened = 0
    case monitored = 1
    case compromised = 2

    public var label: String {
        switch self {
        case .hardened: return "HARDENED"
        case .monitored: return "MONITORED"
        case .compromised: return "COMPROMISED"
        }
    }
}

public enum PackagePolicyFlag: Int32, Sendable {
    case standard = 0
    case googleSystem = 1
    case gameOverlayTarget = 2
    case overlayExcluded = 4
}

public struct SecurityThreatMask: OptionSet, Sendable {
    public let rawValue: UInt32
    public init(rawValue: UInt32) {
        self.rawValue = rawValue
    }

    public static let tracerAttached = SecurityThreatMask(rawValue: 1 << 0)
    public static let fridaMapped = SecurityThreatMask(rawValue: 1 << 1)
    public static let substrateMapped = SecurityThreatMask(rawValue: 1 << 2)
    public static let gadgetMapped = SecurityThreatMask(rawValue: 1 << 3)
    public static let debugPortOpen = SecurityThreatMask(rawValue: 1 << 4)
}

public struct OverlayTelemetrySnapshot: Sendable {
    public var activePackage: String = ""
    public var menuEnabled: Bool = true
    public var overlayVisible: Bool = false
    public var hookRendered: Bool = false
    public var fallbackActive: Bool = false
    public var matchActive: Bool = false
    public var targetLoaded: Bool = false
    public var surfaceWidth: Int32 = 0
    public var surfaceHeight: Int32 = 0
    public var updatedAtMs: UInt64 = 0
}

public struct EngineSecuritySummary: Sendable {
    public var riskScore: Int32 = 0
    public var threatMask: SecurityThreatMask = []
    public var tracerPid: Int32 = 0
    public var posture: SecurityPosture = .hardened
    public var releaseHardened: Bool = false
    public var lastScanMs: UInt64 = 0
}
