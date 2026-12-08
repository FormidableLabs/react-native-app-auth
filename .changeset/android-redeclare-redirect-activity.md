---
"react-native-app-auth": major
---

The Android redirect is now received by `com.rnappauth.RNAppAuthRedirectActivity`, and AppAuth's `RedirectUriReceiverActivity` is removed from the merged manifest. AppAuth's `AuthorizationManagementActivity` stays declared for other AppAuth clients in the app. Apps that re-declared AppAuth's receiver (for several schemes or an https redirect) must re-declare `com.rnappauth.RNAppAuthRedirectActivity` instead, with `tools:node="replace"` and the same intent filters. While the old receiver still takes the redirect, authorize and logout reject with `configuration_error`.
