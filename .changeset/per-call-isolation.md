---
"react-native-app-auth": major
---

Headers, timeouts, the insecure flag, the client secret and `clientAuthMethod` now apply only to the call they are passed to; a concurrent `refresh` no longer changes an `authorize` call's code exchange.
