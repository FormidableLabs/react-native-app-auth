---
"react-native-app-auth": major
---

On Android, a browser step that ends without a result now rejects with `user_cancelled` when the browser had opened, otherwise with `authentication_failed` or `end_session_failed`, instead of leaving the call pending. A newer sign-in or logout is never lost to a browser step that is still closing.
