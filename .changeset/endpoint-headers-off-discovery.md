---
"react-native-app-auth": patch
---

When `refresh` or `register` discovers the issuer's configuration, the discovery request now gets only `additionalHeaders` (with the call's timeout and `dangerouslyAllowInsecureHttpRequests`), on both platforms. `customHeaders.token` and `customHeaders.register` go only to the token and registration endpoints, as the docs say; before, they also went to the discovery document's host. At the endpoint, `customHeaders` still wins over `additionalHeaders`. `authorize` and `prefetchConfiguration` still send `customHeaders.authorize` to discovery.
