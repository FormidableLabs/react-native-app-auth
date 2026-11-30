// swift-tools-version: 6.0
//
// Swift Package Manager manifest for react-native-app-auth.
//
// Consumed by React Native's SPM autolinking (`npx react-native spm`,
// React Native >= 0.87). The autolinker detects this hand-written manifest
// (it has no AUTO-GENERATED marker), treats the library as "self-managed" and
// references it through a symlink at
//
//   <app>/build/generated/autolinking/libs/ReactNativeAppAuth
//
// SwiftPM resolves the relative `.package(path:)` entries below against that
// symlink location, so they point at the app's React Native packages:
//
//   ../../../../xcframeworks -> <app>/build/xcframeworks       (ReactNative)
//   ../../../ios             -> <app>/build/generated/ios      (React-GeneratedCode)
//
// The package/product name must match the Swift name the autolinker derives
// from the npm name ("react-native-app-auth" -> "ReactNativeAppAuth").
//
// CocoaPods users are unaffected: they keep using react-native-app-auth.podspec.

import PackageDescription

let package = Package(
    name: "ReactNativeAppAuth",
    // Must not exceed the iOS 15.0 floor of React Native's generated Autolinked package.
    platforms: [.iOS(.v15)],
    products: [
        .library(name: "ReactNativeAppAuth", targets: ["ReactNativeAppAuth"]),
    ],
    dependencies: [
        .package(name: "ReactNative", path: "../../../../xcframeworks"),
        .package(name: "React-GeneratedCode", path: "../../../ios"),
        // Mirrors the podspec's `s.dependency 'AppAuth', '>= 1.7.6'`.
        .package(url: "https://github.com/openid/AppAuth-iOS.git", "1.7.6"..<"4.0.0"),
    ],
    targets: [
        .target(
            name: "ReactNativeAppAuth",
            dependencies: [
                .product(name: "ReactHeaders", package: "ReactNative"),
                .product(name: "ReactNativeHeaders", package: "ReactNative"),
                .product(name: "ReactNativeDependenciesHeaders", package: "ReactNative"),
                .product(name: "ReactAppHeaders", package: "React-GeneratedCode"),
                .product(name: "AppAuth", package: "AppAuth-iOS"),
            ],
            path: ".",
            sources: [
                "RNAppAuth.m",
                "RNAppAuthPresentation.m",
                "RNAppAuthRedirects.m",
            ],
            // Exposes RNAppAuthAuthorizationFlowManager(.h) & co. to the app so an
            // AppDelegate can `import ReactNativeAppAuth` / `#import <RNAppAuthAuthorizationFlowManager.h>`.
            publicHeadersPath: ".",
            linkerSettings: [
                .linkedFramework("UIKit"),
                .linkedFramework("Foundation"),
            ]
        ),
    ]
)
