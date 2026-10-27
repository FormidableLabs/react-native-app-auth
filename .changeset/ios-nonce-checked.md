---
"react-native-app-auth": major
---

On iOS, the ID token from the code exchange is validated against the original request, so a wrong nonce rejects with `token_exchange_failed`.
