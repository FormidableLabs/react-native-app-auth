---
"react-native-app-auth": major
---

Only the native classes that apps use are public. On Android: `RNAppAuthPackage`, `RNAppAuthModule` with its companion, `RNAppAuthActivity` and `RNAppAuthRedirectActivity`; the other Kotlin classes are `internal`. On iOS: the headers `RNAppAuth.h`, `RNAppAuthAuthorizationFlowManager.h` and `RNAppAuthAuthorizationFlowManagerDelegate.h`; the Swift types of the `react_native_app_auth` module are no longer public (apart from `RNAppAuthCoreBridge`, which the module's Objective-C++ code calls), and `RNAppAuthPresentation.h` and `RNAppAuthRedirects.h` are private headers.
