---
"react-native-app-auth": major
---

On iOS, `resumeExternalUserAgentFlow(with:)` returns `true` for the waiting flow's redirect URL when its single `state` query parameter matches the flow, read as form-urlencoded, and for the flow's redirect URL with no `state`, which rejects the flow. For any other URL, or with no flow waiting, it returns `false` and settles nothing, so pass the URL on. A redirect with another `state` on the custom-browser path no longer rejects the flow.
