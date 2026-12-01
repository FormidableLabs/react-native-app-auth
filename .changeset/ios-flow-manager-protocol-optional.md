---
"react-native-app-auth": major
---

On iOS, the `RNAppAuthAuthorizationFlowManager` protocol on the AppDelegate is needed only for `iosCustomBrowser`. Without it, such a call rejects with `configuration_error` instead of crashing. Expo apps do not need it: the library's Expo AppDelegate subscriber forwards the URLs.
