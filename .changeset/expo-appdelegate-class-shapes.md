---
"react-native-app-auth": patch
---

The Expo config plugin now patches an `AppDelegate` declared `final`, `open` or `internal`, or with the base class `Expo.ExpoAppDelegate`. For any other class declaration it stops with an `AppDelegatePatchError` before it changes the file, instead of patching the URL methods of a class that does not conform to `RNAppAuthAuthorizationFlowManager`.
