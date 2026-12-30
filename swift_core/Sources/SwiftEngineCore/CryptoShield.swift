public enum CryptoShield {
    private static let fnvOffsetBasis: UInt64 = 14695981039346656037
    private static let fnvPrime: UInt64 = 1099511628211

    public static func fnv1a64(_ string: String) -> UInt64 {
        var hash = fnvOffsetBasis
        for byte in string.utf8 {
            hash ^= UInt64(byte)
            hash &*= fnvPrime
        }
        return hash
    }

    public static func decodeXOR(_ encoded: [UInt8], key: UInt8, stride: UInt8 = 11) -> String {
        var bytes: [UInt8] = []
        bytes.reserveCapacity(encoded.count)
        for (idx, value) in encoded.enumerated() {
            let mask = key &+ (UInt8(truncatingIfNeeded: idx) &* stride)
            bytes.append(value ^ mask)
        }
        return String(decoding: bytes, as: UTF8.self)
    }

    public static func deriveSessionToken(seed: String, hostPackage: String, pid: Int32) -> UInt64 {
        let base = fnv1a64(hostPackage) ^ fnv1a64(seed)
        let mixed = (base ^ UInt64(bitPattern: Int64(pid)) &* 0x9E3779B97F4A7C15)
        return (mixed ^ (mixed >> 30)) &* 0xBF58476D1CE4E5B9
    }
}
