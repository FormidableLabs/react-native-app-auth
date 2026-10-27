---
"react-native-app-auth": major
---

On iOS, logout rejects with `configuration_error` for a missing or malformed `idToken` or `postLogoutRedirectUrl` instead of crashing, and with `end_session_failed` when the response's `state` does not match.
