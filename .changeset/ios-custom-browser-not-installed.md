---
"react-native-app-auth": major
---

On iOS, `iosCustomBrowser: 'chrome'`, `'opera'` or `'firefox'` rejects with `browser_not_found` when the browser is not installed or its scheme is missing from `LSApplicationQueriesSchemes`, instead of falling back to the App Store.
