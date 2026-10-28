---
sidebar_position: 2
slug: /token-storage
---

# Token Storage

After sign-in you hold an access token, and often a refresh token and an ID token. Store them securely. The library does not store them for you.

:::danger[Do not use AsyncStorage for tokens]

AsyncStorage is an _unencrypted_ key-value store. Anything in it can be read from a backup or a compromised device.

:::

Use the platform's secure storage instead:

- **iOS: Keychain Services.** Stores small secrets such as tokens and passwords, encrypted by the system.
- **Android: the Android Keystore.** Keeps an encryption key in hardware-backed storage where available; a library uses it to encrypt the values it saves.

React Native has no built-in API for either, so use a library that wraps them.

## Libraries

- [react-native-keychain](https://github.com/oblador/react-native-keychain): Keychain on iOS, Keystore-encrypted storage on Android.
- [expo-secure-store](https://docs.expo.dev/versions/latest/sdk/securestore/): Keychain on iOS, Keystore-encrypted values on Android. Works in Expo development builds and in bare React Native apps.
- [react-native-sensitive-info](https://github.com/mCodex/react-native-sensitive-info): check which Android storage the version you install uses; older versions stored values in plain Shared Preferences.
- [rn-secure-storage](https://github.com/talut/rn-secure-storage)
