---
"react-native-app-auth": major
---

On Android, a logout with no browser the app allows rejects with `browser_not_found`, and one whose browser the user closes rejects with `user_cancelled` (both were `end_session_failed`). A missing `idToken` or `postLogoutRedirectUrl` throws a plain `Error` in JavaScript before the native call.
