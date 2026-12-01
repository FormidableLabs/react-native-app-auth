---
"react-native-app-auth": major
---

With `skipCodeExchange: true`, the result now includes the `nonce` sent with the request, on both platforms, so the server that exchanges the code can check the ID token's `nonce` claim.
