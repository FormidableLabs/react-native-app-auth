---
"react-native-app-auth": major
---

`revoke` with `includeBasicAuth` now builds the Authorization header as the token endpoint does: base64 of the UTF-8 bytes of the form-urlencoded client ID and secret. The old encoding was lossy outside Latin-1.
