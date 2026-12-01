---
"react-native-app-auth": major
---

Registration `clientIdIssuedAt` and `clientSecretExpiresAt` are now correct dates on Android (were 1970 dates), and a secret that never expires leaves `clientSecretExpiresAt` out.
