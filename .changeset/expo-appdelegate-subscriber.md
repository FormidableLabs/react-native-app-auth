---
"react-native-app-auth": major
---

The Expo config plugin no longer edits `AppDelegate.swift` or adds a bridging header. On iOS, an Expo AppDelegate subscriber in the new `ExpoAdapterRNAppAuth` pod, which Expo autolinking installs, passes redirect URLs and universal links to the library. This supports the SDK 58 template, where 9.0 failed to prebuild, and SDK 57 with or without scenes, whatever the AppDelegate looks like. The order of `react-native-app-auth` and `expo-build-properties` in the plugins array no longer matters; `enableSceneSupport` is needed only on SDK 57 scene apps. After you upgrade an Expo app from 9.0 or earlier, run `npx expo prebuild --clean` to remove the `AppDelegate.swift` and bridging-header changes that the earlier plugin made. On SDK 58 with `iosCustomBrowser`, JavaScript's `Linking` also receives the OAuth redirect; ignore the redirect URL in your deep-link handling. Bare React Native apps keep the AppDelegate setup.
