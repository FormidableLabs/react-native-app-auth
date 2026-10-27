---
"react-native-app-auth": major
---

Malformed endpoint URLs, values of the wrong type and non-string map entries now reject with `configuration_error` before any network or browser step, and `null` entries in parameter and header maps are dropped.
