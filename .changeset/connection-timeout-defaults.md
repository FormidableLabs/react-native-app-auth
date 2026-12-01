---
"react-native-app-auth": major
---

An absent `connectionTimeoutSeconds` now means the platform default (15 seconds on Android, 60 on iOS) instead of no timeout, and Android's code exchange honours the timeout.
