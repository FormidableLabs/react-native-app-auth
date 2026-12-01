---
"react-native-app-auth": patch
---

An empty string in `serviceConfiguration` now counts as a missing endpoint. Without an `issuer`, `authorize`, `refresh`, `register`, `logout` and `revoke` reject with `configuration_error` before calling native. Before, `revoke` threw a `TypeError` and the other calls passed the empty endpoint to native.
