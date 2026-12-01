---
"react-native-app-auth": patch
---

Android: a `connectionTimeoutSeconds` below 0.001 now gives a 1 ms timeout. Before, it rounded down to 0 ms, which Android reads as no timeout, so a stalled request never settled.
