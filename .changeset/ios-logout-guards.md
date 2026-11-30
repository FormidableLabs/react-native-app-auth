---
"react-native-app-auth": major
---

On iOS, logout rejects with `configuration_error` for a `postLogoutRedirectUrl` that is not a URL or a value of the wrong type, instead of crashing, and with `end_session_failed` when the response does not carry the request's `state` (with `iosCustomBrowser`, a response with another `state` is ignored).
