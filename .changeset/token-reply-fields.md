---
"react-native-app-auth": patch
---

A token response whose `access_token` is empty or not a string, whose `refresh_token` is not a string, or whose `id_token` is null, empty or not a string now rejects on both platforms: `authorize` and `resumePendingAuthorize` with `token_exchange_failed`, `refresh` with `token_refresh_failed`. The message names the field and holds nothing of the response. A `refresh_token` that is null or empty counts as absent. Before, on Android an empty token field crashed the app (AppAuth threw outside its callback) and JSON null became the string `"null"`; on iOS a non-string `id_token` was dropped and the exchange resolved without the ID token check.
