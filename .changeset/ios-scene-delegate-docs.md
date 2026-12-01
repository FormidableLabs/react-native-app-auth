---
"react-native-app-auth": major
---

Documented the setup for scene-based iOS apps, such as the React Native 0.88 template: offer each URL and web user activity to `resumeExternalUserAgentFlow(with:)` from the `SceneDelegate`, and pass the declined ones to `RCTLinkingManager`'s scene methods. In a scene app the AppDelegate's URL methods are never called.
