---
"react-native-app-auth": major
---

On Android, authorize and logout now check that an activity in the app receives the redirect URI before opening a browser, on the Auth Tab and Custom Tabs paths alike, and reject with `configuration_error` naming the fix when none does. An https redirect used with the Auth Tab needs `RNAppAuthRedirectActivity` declared with an https filter. A redirect the Auth Tab cannot take rejects with `configuration_error` instead of crashing.
