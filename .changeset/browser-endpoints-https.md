---
"react-native-app-auth": major
---

The pages authorize and logout open in the browser, `authorizationEndpoint` and `endSessionEndpoint` (configured or discovered), must use `https://` on both platforms. An `http://` page rejects with `configuration_error` before the browser opens, unless `dangerouslyAllowInsecureHttpRequests` is `true`; there is no exception for `localhost`. Other schemes always reject. Custom-scheme redirect URLs are not affected.

On Android, `prefetchConfiguration` with `warmAndPrefetchChrome` follows the same rule: it does not preload an `http://` authorization endpoint unless `dangerouslyAllowInsecureHttpRequests` is `true`, and it still warms up the browser.
