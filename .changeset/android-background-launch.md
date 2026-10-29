---
"react-native-app-auth": major
---

Android: `authorize` and `logout` called while the app is in the background (from a timer or a push handler, say) now reject at once with `authentication_failed` or `end_session_failed`. Android 10 and later drop the browser launch silently, so the call used to wait until `cancel()`.
