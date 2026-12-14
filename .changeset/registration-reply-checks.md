---
"react-native-app-auth": patch
---

`register` now always settles. A registration response without a non-empty string `client_id` rejects with `registration_failed` on both platforms, and so does one with `client_secret` but no `client_secret_expires_at`, or with only one of `registration_access_token` and `registration_client_uri`. On Android these responses left the promise pending forever (AppAuth-Android returned without calling back) or crashed the app on an empty `client_id`; on iOS a response without `client_id` resolved without `clientId`. A `client_secret_expires_at` of `0` stays valid.
