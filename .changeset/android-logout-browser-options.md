---
"react-native-app-auth": major
---

Android logout now honours `androidPrefersEphemeralSession` and `androidUseAuthTab`, and a logout that finishes after a JS reload or restart is dropped with a log warning. Pass logout the same ephemeral setting as authorize.
