---
"react-native-app-auth": patch
---

Both platforms now read `token_type` and `expires_in` in a token response the same way. A missing, null or empty `token_type` gives `tokenType: "Bearer"` (RFC 6750) instead of rejecting with `token_exchange_failed` or `token_refresh_failed`; on Android an empty one no longer crashes the app. A `token_type` that is neither a string nor null, such as a number, rejects with that code on both platforms. An `expires_in` sent as a string that holds only a decimal number, such as `"3600"`, now gives `accessTokenExpirationDate` on iOS too. Any other `expires_in` value gives no date (a JSON boolean on iOS still reads as 0 or 1 second, in AppAuth-iOS), and neither key stays in the additional parameters.
