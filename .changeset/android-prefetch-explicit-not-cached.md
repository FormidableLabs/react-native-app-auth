---
"react-native-app-auth": patch
---

On Android, endpoints passed to `prefetchConfiguration` together with an `issuer` are no longer remembered for that issuer. A later call that passes only the `issuer` now runs discovery and checks the authorization response's `iss`, as on iOS. Before, it used the prefetched endpoints and skipped the check.
