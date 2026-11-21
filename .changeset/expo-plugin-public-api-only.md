---
"react-native-app-auth": patch
---

The Expo config plugin no longer loads a private file of `@expo/config-plugins`, and it applies its Swift `AppDelegate` patch when it cannot read the Expo SDK version, instead of an Objective-C patch for SDKs it does not support.
