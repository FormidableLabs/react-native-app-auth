---
"react-native-app-auth": major
---

Importing the package without the native module (Jest, web, Expo Go) no longer throws. A call that needs the module fails with `configuration_error` and a linking message instead: `authorize`, `register`, `refresh`, `logout` and `cancel` throw it synchronously, `prefetchConfiguration` rejects with it on Android, and `resumePendingAuthorize` throws it on Android. On iOS and every other platform they resolve `false` and `null` without calling native code.
