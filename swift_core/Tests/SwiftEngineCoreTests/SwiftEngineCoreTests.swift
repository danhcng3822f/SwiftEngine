import Testing
@testable import SwiftEngineCore

@Test func packagePolicyDetectsGoogleWebViewAndTarget() {
    let policy = PolicyEngine()
    let gmsFlags = policy.classifyPackage("com.google.android.gms")
    #expect((gmsFlags & PackagePolicyFlag.googleSystem.rawValue) != 0)
    #expect((gmsFlags & PackagePolicyFlag.overlayExcluded.rawValue) != 0)

    let webViewFlags = policy.classifyPackage("com.google.android.webview")
    #expect((webViewFlags & PackagePolicyFlag.overlayExcluded.rawValue) != 0)

    let targetFlags = policy.classifyPackage("com.daerisoft.thespikerm")
    #expect((targetFlags & PackagePolicyFlag.gameOverlayTarget.rawValue) != 0)

    let regularFlags = policy.classifyPackage("com.example.demo")
    #expect(regularFlags == PackagePolicyFlag.standard.rawValue)
}

@Test func statusJsonIncludesEngineAndMenuFlags() {
    let runtime = SwiftEngineRuntime.shared
    runtime.boot(hostPackage: "top.niunaijun.blackbox", releaseMode: false)
    runtime.setMenuEnabled(true)
    let json = runtime.exportStatusJson()
    #expect(json.contains("\"engine\":\"SwiftEngine/6.3-Core\""))
    #expect(json.contains("\"menuEnabled\":true"))
}
