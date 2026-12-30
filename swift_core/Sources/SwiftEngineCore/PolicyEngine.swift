public final class PolicyEngine {
    // XOR-encoded sensitive package identifiers (decoded transiently in Swift)
    private static let googleCorePrefixBytes: [UInt8] = [
        0x36, 0x0F, 0x06, 0x58, 0xE6, 0xE3, 0xF8, 0xC5, 0xC1, 0xDD, 0xED, 0xAF,
        0xB7, 0x80, 0x9D, 0x95, 0x6C, 0x74, 0x35
    ]
    private static let vendingPkgBytes: [UInt8] = [
        0x36, 0x0F, 0x06, 0x58, 0xE0, 0xE2, 0xF3, 0xD0, 0xC2, 0xD1, 0xA7, 0xE0,
        0xAF, 0x81, 0x81, 0x9E, 0x6C, 0x7E, 0x7C
    ]
    private static let spikePkgBytes: [UInt8] = [
        0x36, 0x0F, 0x06, 0x58, 0xE5, 0xED, 0xF2, 0xD0, 0xC4, 0xCB, 0xAC, 0xA8,
        0xAD, 0xCA, 0x9B, 0x92, 0x60, 0x63, 0x6B, 0x4F, 0x5A, 0x59, 0x35, 0x3F
    ]
    private static let webViewTokenBytes: [UInt8] = [
        0x22, 0x05, 0x09, 0x00, 0xE8, 0xE9, 0xE0
    ]

    public init() {}

    public func classifyPackage(_ packageName: String) -> Int32 {
        if packageName.isEmpty {
            return PackagePolicyFlag.overlayExcluded.rawValue
        }

        let lower = packageName.lowercased()
        let googlePrefix = CryptoShield.decodeXOR(Self.googleCorePrefixBytes, key: 0x55)
        let vendingPkg = CryptoShield.decodeXOR(Self.vendingPkgBytes, key: 0x55)
        let webviewToken = CryptoShield.decodeXOR(Self.webViewTokenBytes, key: 0x55)
        let spikePkg = CryptoShield.decodeXOR(Self.spikePkgBytes, key: 0x55)

        if lower.hasPrefix(googlePrefix) || lower == vendingPkg {
            return PackagePolicyFlag.googleSystem.rawValue | PackagePolicyFlag.overlayExcluded.rawValue
        }
        if lower.contains(webviewToken) {
            return PackagePolicyFlag.overlayExcluded.rawValue
        }
        if lower == spikePkg {
            return PackagePolicyFlag.gameOverlayTarget.rawValue
        }
        return PackagePolicyFlag.standard.rawValue
    }

    public func sanitizeJsonString(_ value: String) -> String {
        var result = ""
        result.reserveCapacity(value.count)
        for ch in value {
            switch ch {
            case "\"": result.append("\\\"")
            case "\\": result.append("\\\\")
            case "\n", "\r", "\t": result.append(" ")
            default: result.append(ch)
            }
        }
        return result
    }
}
