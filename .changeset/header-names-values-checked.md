---
"react-native-app-auth": major
---

`customHeaders` and `additionalHeaders` now throw a config error for a header name that is not an HTTP token or a value with a control character other than tab. On Android such a header crashed the app; if one reaches the connection, it now fails the call instead.
