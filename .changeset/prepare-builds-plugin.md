---
"react-native-app-auth": patch
---

`prepare` now also builds the Expo config plugin, so `npm pack`, `npm publish` and a git install always ship a plugin built from its current source.
