---
"react-native-app-auth": major
---

Android no longer needs the `MainActivity.onActivityResult` patch: the library opens the browser from its own activity and keeps the result itself. Delete the patch; if it stays, `RNAppAuthModule.stashAuthorizationResult` is a deprecated no-op. `AUTHORIZATION_REQUEST_CODE` and `CUSTOM_TAB_PACKAGE_NAME` are deprecated.
