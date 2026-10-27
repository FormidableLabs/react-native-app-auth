---
"react-native-app-auth": major
---

On Android, refresh sends `client_secret` in the request body only for `clientAuthMethod: 'post'`. With `basic` (the default) it goes in the Authorization header only. Set `post` if your provider needs the body secret.
