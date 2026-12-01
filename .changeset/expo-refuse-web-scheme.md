---
"react-native-app-auth": major
---

The Expo config plugin now fails prebuild when the first redirect URL has an `http` or `https` scheme, or none, instead of registering it as a custom scheme. On Android, `https` made the app's redirect activity claim every https link. Use a custom scheme, or set up an https (App Links) redirect by hand.
