---
"react-native-app-auth": patch
---

Android: after `prefetchConfiguration` with `warmAndPrefetchChrome: true`, the next Custom Tab that opens in the warmed-up browser uses the warm-up's session, so it can use the page the browser preloaded. Before, the tab opened on no session and the preload was lost. The Auth Tab is unchanged.
