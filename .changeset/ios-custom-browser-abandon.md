---
"react-native-app-auth": major
---

On iOS with `iosCustomBrowser` and a custom-scheme redirect URL, a scene app that becomes active again without a redirect now rejects the sign-in or logout with `user_cancelled`, as Android does, instead of leaving the call pending. A redirect that arrives later is ignored. Flows with an `https` redirect URL, and apps without scenes, still wait for a redirect or `cancel()`. Mac Catalyst, which ignores `iosCustomBrowser`, is not affected.
