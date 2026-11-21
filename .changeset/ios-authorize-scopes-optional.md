---
"react-native-app-auth": patch
---

On iOS, `authorize` without `scopes` sends no scopes, as on Android, instead of rejecting with `configuration_error`.
