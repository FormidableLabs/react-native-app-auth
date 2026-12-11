---
"react-native-app-auth": patch
---

Android: `claims` and `claims_locales` in `authorize`'s `additionalParameters` now reach the authorization request. Before, AppAuth-Android refused them and the sign-in failed. Like the other browser-only parameters, they are no longer sent with the code exchange on Android. On both platforms, `authorize` now rejects a `claims` value that is not a JSON object with `configuration_error`.
