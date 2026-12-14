---
"react-native-app-auth": patch
---

iOS: when the provider answers discovery, the token request or registration with an HTTP error, `error.nativeError` is now `HTTP status <code>` instead of the whole response body, which could hold tokens or session data. An OAuth error response still gives its `error` as the code and its `error_description` as the message, and other underlying errors (such as a timeout) keep their description.
