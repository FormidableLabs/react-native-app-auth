---
"react-native-app-auth": major
---

On Android, while an authorize or logout waits in a Custom Tab, a redirect whose `state` belongs to another launch (for example the late redirect of a cancelled sign-in) is now dropped, and the flow keeps waiting, as iOS does for a redirect through the AppDelegate. Before, it closed the browser and rejected the waiting flow. A redirect to another path on the redirect scheme is dropped too, whatever its `state`. (On iOS the AppDelegate path ignores such a URL too; the default sign-in sheet closes and rejects with `user_cancelled`.) A redirect with no `state` to the flow's redirect URL still rejects the flow, with the provider's `error` or a state mismatch. With no flow waiting, the redirect still reaches `resumePendingAuthorize`.
