---
"react-native-app-auth": major
---

On iOS, `dangerouslyAllowInsecureHttpRequests` is now enforced as on Android: without it, a request to a plain `http://` URL (discovery, also for logout, the code exchange, refresh, registration) fails before it is sent. An `http://` issuer rejects with `service_configuration_fetch_error`; an `http://` endpoint in `serviceConfiguration` rejects with the call's own code, and `error.nativeError` gives the reason. The browser pages (`authorizationEndpoint`, `endSessionEndpoint`) are not checked on either platform. Pass the flag in development, and keep the App Transport Security exception.
