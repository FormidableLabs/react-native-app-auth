---
"react-native-app-auth": patch
---

A `connectionTimeoutSeconds` of `0`, a negative number, `NaN` or `Infinity` now fails the call with a plain `Error` (no `code`) before any request; 9.x accepted them. Pass a number greater than 0, or leave it out for the platform default.
