---
"react-native-app-auth": major
---

On Android, while an authorize or logout waits in a Custom Tab, a redirect whose `state` is missing or belongs to another launch (for example the late redirect of a cancelled sign-in) is now dropped, and the flow keeps waiting, as on iOS. Before, it closed the browser and rejected the waiting flow. With no flow waiting, the redirect still reaches `resumePendingAuthorize`.
