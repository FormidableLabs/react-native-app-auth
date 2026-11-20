---
"react-native-app-auth": major
---

`additionalParameters` is now required in the types of `AuthorizeCodeResult`, `RefreshResult` and `RegistrationResponse`, as the two maps of `AuthorizeTokenResult` already were. Both platforms always return the map, empty when the provider sent no other parameters. A hand-built result, for example in a test mock, needs `additionalParameters: {}`.
