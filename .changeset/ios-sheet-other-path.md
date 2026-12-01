---
"react-native-app-auth": patch
---

On iOS, when the sign-in or logout sheet closes on a URL with the redirect URL's scheme that is not the redirect URL (for example another path), the flow now rejects with `user_cancelled`. Before, the sheet closed and the flow kept waiting until `cancel()`, and the next sign-in rejected with `authentication_in_progress`.
