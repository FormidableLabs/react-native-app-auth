---
"react-native-app-auth": major
---

Closing the sign-in or logout browser now rejects with `user_cancelled` on both platforms (was `authentication_failed` on iOS and `authentication_error` on Android). On iOS, a failure to present the sheet rejects with `authentication_failed` or `end_session_failed`.
