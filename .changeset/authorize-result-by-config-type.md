---
"react-native-app-auth": major
---

The config type now selects `authorize`'s result type: `AuthConfiguration` resolves `AuthorizeTokenResult`, `CodeAuthConfiguration` (`skipCodeExchange: true`) resolves `AuthorizeCodeResult`, and `AnyAuthConfiguration` resolves the `AuthorizeResult` union. A config typed `AuthConfiguration` with `skipCodeExchange: true` no longer compiles, and an untyped config with `skipCodeExchange: true` resolves the union, because TypeScript widens the flag to `boolean`; type it `CodeAuthConfiguration` or write `true as const`.
