import CSwiftPlatform

public final class SecurityInspector {
    public init() {}

    public func evaluate(releaseHardened: Bool, deepScan: Bool) -> EngineSecuritySummary {
        if releaseHardened {
            se_disable_dumpable()
        }

        let procAudit = se_scan_proc_environment()
        var mask = SecurityThreatMask(rawValue: procAudit.threat_flags)
        var score: Int32 = 0

        if mask.contains(.tracerAttached) || procAudit.tracer_pid > 0 {
            score += 45
        }
        if mask.contains(.fridaMapped) || mask.contains(.gadgetMapped) {
            score += 40
        }
        if mask.contains(.substrateMapped) {
            score += 25
        }

        if deepScan {
            let ports: [UInt16] = [27042, 27043, 23946]
            for port in ports where se_probe_local_port(port) {
                mask.insert(.debugPortOpen)
                score += 25
                break
            }
        }

        if score > 100 {
            score = 100
        }

        let posture: SecurityPosture
        if score >= 50 {
            posture = .compromised
        } else if score >= 20 {
            posture = .monitored
        } else {
            posture = .hardened
        }

        return EngineSecuritySummary(
            riskScore: score,
            threatMask: mask,
            tracerPid: procAudit.tracer_pid,
            posture: posture,
            releaseHardened: releaseHardened,
            lastScanMs: se_monotonic_ms()
        )
    }
}
