---
"react-native-app-auth": major
---

Values of the wrong type and non-string map entries now reject with `configuration_error` before any network or browser step, and `null` entries in parameter and header maps are dropped. On iOS a malformed endpoint URL rejects with `configuration_error` too; Android does not check endpoint URLs up front.
