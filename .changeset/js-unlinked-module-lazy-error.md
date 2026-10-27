---
"react-native-app-auth": major
---

Importing the package without the native module (Jest, web, Expo Go) no longer throws; each call rejects with `configuration_error` and a linking message instead.
