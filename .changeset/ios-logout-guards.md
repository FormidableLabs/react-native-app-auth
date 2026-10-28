---
"react-native-app-auth": major
---

On iOS, logout rejects with `configuration_error` for a `postLogoutRedirectUrl` that is not a URL or a value of the wrong type, instead of crashing, and with `end_session_failed` when the response's `state` does not match. A missing `idToken` or `postLogoutRedirectUrl` throws a plain `Error` in JavaScript before the native call.
