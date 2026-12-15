---
"react-native-app-auth": minor
---

The Expo config plugin now registers the scheme of every URL in `redirectUrls`, not only the first. On iOS each scheme goes into `Info.plist`. On Android the later schemes go into an intent filter of the library's redirect activity in the app's manifest. The plugin marks that entry with a `com.rnappauth.expo-plugin` meta-data item, and leaves any declaration of the activity without the marker, from the app or another plugin, as it is. Before, a redirect URL with a second scheme failed on Android with `configuration_error` and did not reach an iOS app. `ios.urlScheme` and `android.appAuthRedirectScheme` replace the first URL's scheme only, and later `http` or `https` URLs are skipped. Every entry is read as the first one is: a bare scheme such as `oauthredirect` registers that scheme in any position, and an entry with no valid scheme, such as `:/cb`, stops the prebuild with an error.
