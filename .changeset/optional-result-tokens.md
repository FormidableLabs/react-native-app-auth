---
"react-native-app-auth": major
---

`idToken`, `refreshToken` and `accessTokenExpirationDate` are now optional on `AuthorizeTokenResult` and `RefreshResult`, matching what both platforms return: a value the provider did not send is left out (9.x returned `""` on iOS and `null` on Android). `RefreshResult.refreshToken` is never `null`. When a refresh result has no `refreshToken`, keep the one you sent; check `idToken` and `accessTokenExpirationDate` before you use them. `authorizeAdditionalParameters` and `tokenAdditionalParameters` are no longer optional on `AuthorizeTokenResult`: both are always present, an empty object at least, so only test mocks that build the result need updating.
