---
"react-native-app-auth": major
---

The Expo config plugin no longer patches `MainActivity` on Android. Run `npx expo prebuild --clean` after upgrading; a leftover patch is harmless.
