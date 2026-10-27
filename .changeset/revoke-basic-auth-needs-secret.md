---
"react-native-app-auth": major
---

`revoke` with `includeBasicAuth: true` and no `clientSecret` now rejects before sending a request (it used to send `undefined` as the secret).
