---
"react-native-app-auth": patch
---

Android: a `prefetchConfiguration({ warmAndPrefetchChrome: true })` whose discovery answers after the module was invalidated (a JS reload, or the app closing) no longer warms up the browser again, so it no longer binds a browser service that nothing releases.
