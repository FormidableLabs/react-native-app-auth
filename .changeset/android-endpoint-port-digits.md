---
"react-native-app-auth": patch
---

Android: a `serviceConfiguration` endpoint whose port is not digits only, such as `https://issuer.example:abc/token`, now rejects with `configuration_error` before any network or browser step, as on iOS. Before, Android accepted it, and the call failed later.
