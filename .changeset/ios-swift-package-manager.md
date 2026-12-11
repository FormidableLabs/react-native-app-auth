---
'react-native-app-auth': minor
---

Support Swift Package Manager on iOS. The library ships `ios/Package.swift`, which React Native's SwiftPM autolinking (React Native 0.87 and later) uses as is, and declares its SwiftPM name, `ReactNativeAppAuth`, in `package.json` (`swiftpmConfig`). SwiftPM fetches AppAuth-iOS from its own package, 3.0.0 up to 4.0.0, and so resolves the latest 3.x release; CocoaPods stays on AppAuth-iOS 3.0.0, its last CocoaPods release. A Swift AppDelegate in a SwiftPM app can `import ReactNativeAppAuth` instead of using a bridging header. CocoaPods and Expo apps are unchanged. The package needs React Native's local binaries, the default of `react-native spm add`; React Native's remote package mode is not supported.
