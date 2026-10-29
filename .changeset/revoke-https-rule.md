---
"react-native-app-auth": major
---

`revoke` now follows the https rule of the native calls on both platforms: a plain `http://` issuer or revocation endpoint, configured or discovered, rejects with `configuration_error` before anything is sent unless `dangerouslyAllowInsecureHttpRequests` is `true`, and other schemes are always refused. `revoke`'s config type accepts the flag.
