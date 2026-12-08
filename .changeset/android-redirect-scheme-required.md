---
"react-native-app-auth": major
---

The library no longer supplies a default `appAuthRedirectScheme` manifest placeholder. Set `manifestPlaceholders = [appAuthRedirectScheme: '<scheme>']` in `android/app/build.gradle`, or re-declare `com.rnappauth.RNAppAuthRedirectActivity`; otherwise the manifest merge fails.
