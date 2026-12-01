---
"react-native-app-auth": major
---

The Expo config plugin now checks its options at prebuild. It stops with an error when no redirect scheme is given (for example, `redirectUrls` is missing or misspelled), when `redirectUrls` is not an array of strings, when an option name is unknown, or when a scheme is not a valid URL scheme. The `http`/`https` check now also covers `ios.urlScheme` and `android.appAuthRedirectScheme`, and a platform block without a scheme no longer removes the scheme from `redirectUrls` on that platform. An upper-case scheme gives a warning, because Android matches schemes case-sensitively.
