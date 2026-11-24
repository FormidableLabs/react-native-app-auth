---
"react-native-app-auth": major
---

`prefetchConfiguration` and `resumePendingAuthorize` now check the configuration on every platform before they resolve `false` and `null` on iOS. An invalid configuration rejects with `configuration_error` on iOS too, so it is found before an Android test.
