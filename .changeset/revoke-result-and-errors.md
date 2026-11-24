---
"react-native-app-auth": major
---

`revoke` now resolves with no value when the revocation endpoint answers 2xx, and rejects with the new code `revoke_failed` for any other status (the message names it), for a request that cannot be sent (the original error is the `cause`) and on its timeout. 9.x resolved the `fetch` `Response`, also for HTTP errors. Discovery failures, including a status other than 2xx and invalid JSON, reject with `service_configuration_fetch_error` and keep the original error as the `cause`, and an issuer with a trailing slash no longer gives a `//.well-known` URL. `revoke` now reads `connectionTimeoutSeconds` and aborts each request after it (default 15 seconds on both platforms; 9.x had none on Android). Its configuration type is exported as `RevokeAuthConfiguration`. `revoke` still follows HTTP redirects: React Native's `fetch` cannot refuse them.
