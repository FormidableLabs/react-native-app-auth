---
"react-native-app-auth": patch
---

Both platforms now read a token response the same way. A missing or empty `token_type` gives `tokenType: "Bearer"` (RFC 6750) instead of rejecting with `token_exchange_failed` or `token_refresh_failed`; on Android an empty one no longer crashes the app. An `expires_in` sent as a numeric string, such as `"3600"`, now gives `accessTokenExpirationDate` on iOS too. Any other `expires_in` value gives no date, and neither key stays in the additional parameters.
