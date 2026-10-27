---
"react-native-app-auth": major
---

The authorization response's `iss` parameter is now checked against the discovered issuer on both platforms: it must be present when discovery advertises `authorization_response_iss_parameter_supported`, and must match when present. A failure rejects with `authentication_error` before the code exchange. Explicit `serviceConfiguration` endpoints are not checked.
