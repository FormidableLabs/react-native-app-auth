---
"react-native-app-auth": major
---

`prefetchConfiguration` now resolves a boolean: on Android whether the configuration was fetched, and `false` on iOS. It no longer hangs, and the warm-up binds the browser that `androidAllowCustomBrowsers` selects and preloads the authorization endpoint.
