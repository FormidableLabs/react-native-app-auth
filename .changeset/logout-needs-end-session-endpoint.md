---
"react-native-app-auth": patch
---

`logout` rejects with `configuration_error` ("The service configuration has no endSessionEndpoint") before it opens a browser when the service configuration has no end-session endpoint, whether the app passed the endpoints or discovery found none. iOS stopped on an assertion in Debug builds, and Android rejected with `end_session_failed`.
