---
"react-native-app-auth": major
---

The Expo config plugin now stops with an `AppDelegatePatchError` when it cannot safely place its code in `AppDelegate.swift`, naming the methods to change by hand, and patches an existing `open url` or `continue` method in place instead of adding a duplicate.
