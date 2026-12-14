---
"react-native-app-auth": patch
---

A `token_type` in a token response that is neither a string nor null, such as a number, now rejects on both platforms: `authorize` and `resumePendingAuthorize` with `token_exchange_failed`, `refresh` with `token_refresh_failed`. Before, it gave `tokenType: "Bearer"`. A missing, null or empty `token_type` still gives `"Bearer"`.
