---
"react-native-app-auth": major
---

A `connectionTimeoutSeconds` of `0`, a negative number, `NaN` or `Infinity` now rejects the call with `configuration_error` before any request; 9.x accepted them. Pass a number greater than 0, or leave it out for the platform default.
