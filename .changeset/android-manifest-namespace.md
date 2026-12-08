---
'react-native-app-auth': patch
---

Android: the library manifest no longer sets `package`; the Gradle `namespace` sets it. App builds no longer warn about it.
