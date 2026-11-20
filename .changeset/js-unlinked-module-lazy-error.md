---
"react-native-app-auth": major
---

Importing the package without the native module (Jest, web, Expo Go) no longer throws. A call that needs the module rejects with `configuration_error` and a linking message instead. On iOS and every other platform `prefetchConfiguration` and `resumePendingAuthorize` resolve `false` and `null` without calling native code.
