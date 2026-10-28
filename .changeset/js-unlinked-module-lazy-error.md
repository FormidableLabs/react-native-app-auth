---
"react-native-app-auth": major
---

Importing the package without the native module (Jest, web, Expo Go) no longer throws. A call that needs the module fails with `configuration_error` and a linking message instead: `authorize`, `register`, `refresh`, `logout` and `cancel` throw it synchronously, and `prefetchConfiguration` rejects with it on Android. On iOS and every other platform it resolves `false` without calling native code.
