---
"react-native-app-auth": major
---

The Expo config plugin supports the SDK 58 template: it adds the AppDelegate's `open url` and `continue` methods, which offer the URL to the library before calling `super`. `enableSceneSupport` is needed only on SDK 57. On SDK 58 with `iosCustomBrowser`, JavaScript's `Linking` also receives the OAuth redirect; ignore the redirect URL in your deep-link handling.
