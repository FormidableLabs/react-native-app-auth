---
"react-native-app-auth": major
---

`revoke` now keeps the network error as the `cause` of its `Failed to revoke token` error, and is typed `Promise<Response>`. It still resolves the response on HTTP errors; check `response.ok`.
