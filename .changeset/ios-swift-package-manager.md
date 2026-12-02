---
'react-native-app-auth': minor
---

Support Swift Package Manager on iOS. The library ships `ios/Package.swift`, which React Native's SwiftPM autolinking (React Native 0.87 and later) uses as is, and declares its SwiftPM name, `ReactNativeAppAuth`, in `package.json` (`swiftpmConfig`). SwiftPM fetches AppAuth-iOS from its own package, 3.0.0 up to 4.0.0. CocoaPods and Expo apps are unchanged.
