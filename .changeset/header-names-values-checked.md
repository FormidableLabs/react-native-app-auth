---
"react-native-app-auth": major
---

`customHeaders` and `additionalHeaders` now reject the call with `configuration_error` for a header name that is not an HTTP token or a value with a control character other than tab, before any request. On Android such a header crashed the app; if one reaches the connection, it now fails the call instead.
