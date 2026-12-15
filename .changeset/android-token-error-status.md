---
"react-native-app-auth": patch
---

Android: a token request answered with an HTTP error status now rejects with `token_exchange_failed` or `token_refresh_failed` and the message `HTTP status <code>`, unless the reply is a 4xx JSON object with a string `error` (an OAuth error response), which still gives that `error` as the code. Before, AppAuth-Android read any other error reply as a token response: one with an empty token field crashed the app, and one with tokens resolved the call. A 5xx reply with an OAuth `error`, and a 4xx reply whose `error` is not a string, now give the fallback code, as on iOS.
