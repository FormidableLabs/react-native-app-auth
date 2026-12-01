---
"react-native-app-auth": major
---

Android recovery after process death or a JS reload now works without the `MainActivity` patch, and a result is claimed once. A new `authorize` or `logout` discards an orphaned result with a log warning, so call `resumePendingAuthorize()` at startup before any `authorize()`.
