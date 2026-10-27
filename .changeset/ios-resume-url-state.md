---
"react-native-app-auth": major
---

On iOS, `resumeExternalUserAgentFlow(with:)` returns `true` only for a URL whose single `state` query parameter matches the waiting flow, read as form-urlencoded. For any other URL, or with no flow waiting, it returns `false` and settles nothing, so pass the URL on. A wrong-state redirect on the custom-browser path no longer rejects the flow.
