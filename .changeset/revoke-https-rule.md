---
"react-native-app-auth": major
---

`revoke` now follows the https rule of the other calls on both platforms: it sends nothing to a plain `http://` issuer or revocation endpoint unless `dangerouslyAllowInsecureHttpRequests` is `true`. A configured `http://` issuer or endpoint rejects with `configuration_error`, and an `http://` endpoint from the discovery document rejects with `revoke_failed`. Other schemes are always refused. `revoke`'s config type accepts the flag.
