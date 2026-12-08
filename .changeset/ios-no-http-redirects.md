---
"react-native-app-auth": major
---

On iOS, discovery, the code exchange, refresh and registration no longer follow HTTP redirects, as on Android, so headers and request bodies never go to another host (#1142). A 3xx response fails the call with its usual code.
