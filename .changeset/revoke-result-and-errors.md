---
"react-native-app-auth": major
---

`revoke` now sends its request from the native module on both platforms, like the other calls, and follows no HTTP redirect: a 3xx answer rejects with `revoke_failed`. If your provider redirects the revocation URL, put the final URL in `serviceConfiguration.revocationEndpoint`. 9.x used React Native's `fetch`, which followed redirects and sent the token, and with `includeBasicAuth` the client credentials, to the new address. `revoke` therefore needs the native module: without it (Jest without a mock, web, Expo Go) it rejects with the linking `configuration_error`.

`revoke` now resolves with no value when the revocation endpoint answers 2xx, and rejects with the new code `revoke_failed` for any other status (the message names it), for a request that cannot be sent (the platform's message is in `nativeError`) and on its timeout. 9.x resolved the `fetch` `Response`, also for HTTP errors. Discovery failures, including a document without a `revocation_endpoint`, reject with `service_configuration_fetch_error`, and an issuer with a trailing slash no longer gives a `//.well-known` URL. `revoke` now reads `connectionTimeoutSeconds` and bounds each request with it (default 15 seconds on both platforms; 9.x had none on Android). Its configuration type is exported as `RevokeAuthConfiguration`.
