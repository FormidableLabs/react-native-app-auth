---
"react-native-app-auth": patch
---

`error.nativeError` no longer holds the provider's response body, which could hold tokens or session data. On iOS, when the provider answers discovery, the token request or registration with an HTTP error, it is `HTTP status <code>`. On Android, when the reply to one of these requests is not JSON (for example an HTML error page from a proxy), it is `The response is not valid JSON`; before, it quoted the reply. An OAuth error response still gives its `error` as the code and its `error_description` as the message, and other causes (such as a timeout) keep their description.
