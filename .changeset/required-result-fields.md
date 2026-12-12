---
"react-native-app-auth": major
---

A token result without `accessToken` now rejects instead of resolving with the field missing: `authorize` and `resumePendingAuthorize` with `token_exchange_failed`, `refresh` with `token_refresh_failed`. A token response without `token_type` gives `tokenType: "Bearer"` instead (see the token reply note). A `skipCodeExchange` result without `authorizationCode` rejects with `authentication_failed`. Both platforms behave the same.
