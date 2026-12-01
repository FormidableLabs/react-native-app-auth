// swift-tools-version:5.9
// Tests for the Foundation-only core in ios/Core, run on the Mac with `yarn test:swift`. Not part of
// the published package: the pod builds ios/ itself. Sources/RNAppAuthCore is a symlink to ios/Core,
// because SwiftPM takes no target path outside the package root.
import PackageDescription

let package = Package(
  name: "RNAppAuthCore",
  platforms: [.macOS(.v13)],
  targets: [
    .target(name: "RNAppAuthCore"),
    .testTarget(name: "RNAppAuthCoreTests", dependencies: ["RNAppAuthCore"]),
  ]
)
