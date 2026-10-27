---
"react-native-app-auth": major
---

On Android, `dangerouslyAllowInsecureHttpRequests` now allows plain `http://` URLs only; `https://` certificates and host names are always verified. Use a network security config for development certificates.
