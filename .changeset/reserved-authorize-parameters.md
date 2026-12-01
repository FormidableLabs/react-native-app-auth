---
"react-native-app-auth": major
---

`authorize` rejects `client_id`, `redirect_uri`, `response_type`, `scope`, `code_challenge` and `code_challenge_method` in `additionalParameters` on both platforms. iOS sent them as duplicates of the parameters the library sets; Android already refused them natively. `state` and `nonce` stay allowed as overrides.
