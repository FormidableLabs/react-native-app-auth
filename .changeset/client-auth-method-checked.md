---
"react-native-app-auth": major
---

`clientAuthMethod` other than `'basic'` or `'post'` now rejects with `configuration_error` before any request. 9.x sent Basic authentication for any other value, such as `'none'` or `'client_secret_post'`.
