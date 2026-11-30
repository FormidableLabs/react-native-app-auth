---
"react-native-app-auth": major
---

On iOS, a logout redirect that carries an OAuth `error` now rejects with that error as the code and `error_description` as the message, as on Android. Before, iOS resolved the logout.
