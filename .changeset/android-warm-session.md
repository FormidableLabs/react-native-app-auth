---
"react-native-app-auth": patch
---

Android: after `prefetchConfiguration` with `warmAndPrefetchChrome: true`, the next Custom Tab that opens in the warmed-up browser uses the warm-up's session, so it can use the connection the warm-up prepared. Before, the tab opened on no session. The Auth Tab is unchanged. A warm-up that was released or replaced while its service callback ran no longer offers its session.
