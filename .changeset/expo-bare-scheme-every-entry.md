---
"react-native-app-auth": patch
---

Expo config plugin: a later `redirectUrls` entry that is a bare scheme, such as `oauthredirect`, now registers that scheme, as the first entry already did. Before, it stopped the prebuild with an error.
