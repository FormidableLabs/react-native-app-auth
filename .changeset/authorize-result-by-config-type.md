---
"react-native-app-auth": major
---

The config type now selects `authorize`'s result type: `AuthConfiguration` resolves `AuthorizeTokenResult`, `CodeAuthConfiguration` (`skipCodeExchange: true`) resolves `AuthorizeCodeResult`, and `AnyAuthConfiguration` resolves the `AuthorizeResult` union. A config typed `AuthConfiguration` with `skipCodeExchange: true` no longer compiles.
