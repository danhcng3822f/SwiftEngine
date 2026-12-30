// swift-tools-version: 6.0
import PackageDescription

let package = Package(
    name: "SwiftEngineCore",
    products: [
        .library(
            name: "SwiftEngineCore",
            type: .dynamic,
            targets: ["SwiftEngineCore", "CSwiftPlatform"]
        ),
    ],
    targets: [
        .target(
            name: "CSwiftPlatform",
            publicHeadersPath: "include",
            cSettings: [
                .define("SWIFT_ANDROID_BUILD", .when(platforms: [.android])),
            ]
        ),
        .target(
            name: "SwiftEngineCore",
            dependencies: ["CSwiftPlatform"],
            swiftSettings: [
                .swiftLanguageMode(.v6),
            ]
        ),
        .testTarget(
            name: "SwiftEngineCoreTests",
            dependencies: ["SwiftEngineCore"],
            swiftSettings: [
                .swiftLanguageMode(.v6),
            ]
        ),
    ]
)
