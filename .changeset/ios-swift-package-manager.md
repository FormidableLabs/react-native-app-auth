---
'react-native-app-auth': minor
---

Support Swift Package Manager on iOS. The library now ships `ios/Package.swift`, which React Native's SPM autolinking (`npx react-native spm`, React Native 0.87 and later) uses directly. AppAuth-iOS comes from its own Swift package, in the same version range as the podspec (`>= 1.7.6`, below 4.0.0). CocoaPods apps are unchanged.
