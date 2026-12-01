---
"react-native-app-auth": minor
---

`resumePendingAuthorize` now takes `additionalHeaders` and sends them with the recovered code exchange, as `authorize` does. It checks them like the other header options.
