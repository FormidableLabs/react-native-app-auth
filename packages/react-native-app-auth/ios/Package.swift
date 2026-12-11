// swift-tools-version: 6.0
// React Native's SwiftPM autolinking (React Native 0.87 and later) uses this manifest as is. CocoaPods
// apps use react-native-app-auth.podspec and never read it.
//
// React Native links this folder as <app>/build/generated/autolinking/libs/ReactNativeAppAuth and
// resolves the relative paths below from there: ../../../../xcframeworks is <app>/build/xcframeworks
// and ../../../ios is <app>/build/generated/ios (the app's Codegen output, RNAppAuthSpec included).
// React Native's remote package mode (RN_SPM_REMOTE_URL) has no local xcframeworks package, so it is
// not supported. The package and product name must equal `swiftpmConfig.name` in package.json.
import PackageDescription

let reactHeaders: [Target.Dependency] = [
  .product(name: "ReactHeaders", package: "ReactNative"),
  .product(name: "ReactNativeHeaders", package: "ReactNative"),
  .product(name: "ReactNativeDependenciesHeaders", package: "ReactNative"),
  .product(name: "ReactAppHeaders", package: "React-GeneratedCode"),
]

let package = Package(
  name: "ReactNativeAppAuth",
  // Not above React Native's own iOS floor for SwiftPM, or the app's package graph does not resolve.
  platforms: [.iOS(.v15), .macCatalyst(.v15)],
  products: [
    .library(name: "ReactNativeAppAuth", targets: ["ReactNativeAppAuth"]),
  ],
  dependencies: [
    .package(name: "ReactNative", path: "../../../../xcframeworks"),
    .package(name: "React-GeneratedCode", path: "../../../ios"),
    .package(url: "https://github.com/openid/AppAuth-iOS.git", "3.0.0"..<"4.0.0"),
  ],
  targets: [
    // The Swift core and its AppAuth adapter: one module, as in the pod, so the core's types stay
    // internal. A SwiftPM target cannot mix Swift with Objective-C.
    .target(
      name: "RNAppAuthSwift",
      dependencies: [
        .product(name: "AppAuthCore", package: "AppAuth-iOS"),
        .product(name: "AppAuth", package: "AppAuth-iOS"),
      ],
      path: ".",
      sources: ["Core", "AppAuthBridge"]
    ),
    // The TurboModule, the presenter lookup and the redirect router. An Objective-C++ file cannot
    // import a Swift module, so RNAppAuth.mm reaches the Swift core through SwiftPM/RNAppAuthSwiftBridge.
    .target(
      name: "ReactNativeAppAuth",
      dependencies: reactHeaders + ["RNAppAuthSwift"],
      path: ".",
      sources: [
        "RNAppAuth.mm",
        "RNAppAuthPresentation.m",
        "RNAppAuthRedirects.m",
        "SwiftPM/RNAppAuthSwiftBridge.m",
      ],
      // Apps import RNAppAuthAuthorizationFlowManager.h from a bridging header, as with CocoaPods.
      publicHeadersPath: ".",
      cxxSettings: [
        // React Native's prebuilt C++ is built with the same DEBUG/NDEBUG state.
        .define("DEBUG", .when(configuration: .debug)),
        .define("NDEBUG", .when(configuration: .release)),
      ],
      linkerSettings: [
        .linkedFramework("UIKit"),
      ]
    ),
  ],
  swiftLanguageModes: [.v5],
  cxxLanguageStandard: .cxx20
)
