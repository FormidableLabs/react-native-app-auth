---
"react-native-app-auth": patch
---

A provider `error` in the authorization or logout redirect now counts only after the `state` check and, for `authorize`, the `iss` check (RFC 9207). A redirect with an `error` and a missing or mismatched `state` rejects with `authentication_error` (`end_session_failed` for logout), and one that fails the `iss` check rejects with `authentication_error`, on both platforms. Before, the unverified `error` became the rejection code.
