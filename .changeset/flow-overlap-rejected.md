---
"react-native-app-auth": major
---

Starting `authorize` or `logout` while either is in flight now rejects the new call with `authentication_in_progress` on both platforms. iOS used to replace the running flow, and Android checked authorize only.
