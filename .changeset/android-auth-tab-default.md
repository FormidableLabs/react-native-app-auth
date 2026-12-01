---
"react-native-app-auth": major
---

Android now opens sign-in and logout in Chrome's Auth Tab by default where the browser supports it (Chrome 137+), and in a Custom Tab otherwise. Set `androidUseAuthTab: false` to keep Custom Tabs. `androidTrustedWebActivity: true` keeps Custom Tabs. An Auth Tab verification failure or timeout rejects with `authentication_error` (`end_session_failed` for logout).
