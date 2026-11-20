---
"react-native-app-auth": major
---

Every call now reports a configuration error by rejecting with `configuration_error`; none throws synchronously. This covers the argument checks in JavaScript (9.x threw a plain `Error` without a `code` from `authorize`, `register`, `refresh` and `logout`), a missing configuration object (9.x: a `TypeError`) and the linking error. Messages are unchanged, and `isAppAuthError` is now true for these errors. `await` the call inside `try`/`catch`, or use `.catch()`. When the discovery document has no `revocation_endpoint`, `revoke` rejects with `service_configuration_fetch_error`. The package no longer depends on `invariant`.
