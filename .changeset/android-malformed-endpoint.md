---
"react-native-app-auth": patch
---

A `serviceConfiguration` endpoint must be an absolute URL with a scheme and a non-empty host, and a port, if any, of digits only. One that is not, such as `oauth/token`, `https://:8443/token` or `https://issuer.example:abc/token`, now rejects with `configuration_error` (`serviceConfiguration.<key> is not a URL`) before any network or browser step, on both platforms. Before, Android accepted any string and the call failed later, at the step that used the endpoint, with that step's code, and iOS accepted a relative path, and from iOS 17 nearly any string. Hosts such as `keycloak_dev`, `例え.jp` and `[::1]` are accepted on both; on iOS 16 and earlier, pass a non-ASCII host in punycode. Android still rejects a URL that `java.net.URI` cannot parse, such as a path with a space, which iOS accepts.
