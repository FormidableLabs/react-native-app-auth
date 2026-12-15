---
sidebar_position: 1
slug: /usage/expo-setup
---

# Expo Setup

:::info[Upgrading from 9.x?]

Read the [migration guide](../migrating-to-v10) too.

:::

The library ships an Expo config plugin. It sets up the redirect URL scheme on iOS and Android when you run `npx expo prebuild`.

You need:

- Expo SDK 57 or later
- a development build (Continuous Native Generation). Expo Go does not include this native module.

## 1. Install the library

```bash
npx expo install react-native-app-auth
```

The plugin loads `@expo/config-plugins` through your app's `expo` package, an optional peer dependency (`expo >=57`) of this library. This also works with isolated installs such as pnpm.

## 2. Add the plugin

Add the plugin to `app.json` (or `app.config.js`):

```json
{
  "expo": {
    "plugins": [
      [
        "react-native-app-auth",
        {
          "redirectUrls": ["com.yourapp.scheme://oauth"]
        }
      ]
    ]
  }
}
```

- `redirectUrls` (required): an array of your OAuth redirect URLs. The plugin registers the scheme (the part before `:`, or the whole entry when it has no `:`) of every URL on iOS and Android. The first URL must have a custom scheme. A later URL with an `http` or `https` scheme is not registered (see [Limits](#limits)).
- Example: for `"com.myapp://oauth"`, the scheme is `com.myapp`.
- `ios.urlScheme` and `android.appAuthRedirectScheme` (optional): a different scheme for one platform. Each one replaces the scheme of the first URL in `redirectUrls`, on its platform only.

On Android, the first scheme goes into the `appAuthRedirectScheme` manifest placeholder, and the later schemes into an intent filter of `com.rnappauth.RNAppAuthRedirectActivity` in the app's `AndroidManifest.xml`. The plugin marks its own entry with a `com.rnappauth.expo-plugin` meta-data item. If your manifest, or another plugin, declares that activity without the marker, the plugin leaves that declaration alone and warns about the schemes it did not add.

The plugin checks its options when prebuild starts, and stops with an error when:

- no scheme is given, for example when `redirectUrls` is missing or misspelled;
- `redirectUrls` is not an array of strings;
- an option name is unknown;
- a scheme is not a valid URL scheme: it must start with a letter and hold only letters, digits, `+`, `-` and `.`;
- the first scheme, or a platform scheme, is `http` or `https` (see [Limits](#limits)).

Use a lower-case scheme. Android matches schemes case-sensitively, so the plugin warns about upper-case letters.

:::note[Choose a scheme only your app uses]

Make the scheme different from the one your deep links use (React Navigation, Expo Router). On Android, if another app on the device registers the same scheme, Android can show a chooser when the redirect comes back, and the user may pick the wrong app. Your application ID (`com.mycompany.myapp`) is a safe choice.

:::

### iOS scenes on SDK 57

:::note[SDK 58 and later: skip this section]

On SDK 57, an app that uses iOS scenes also needs `expo-build-properties` with `enableSceneSupport`. On iOS 27, UIKit stops an app without scenes at launch (an Apple rule), so an SDK 57 app that runs on iOS 27 needs this setup.

```bash
npx expo install expo-build-properties
```

The order of the two plugins does not matter.

```json
{
  "expo": {
    "plugins": [
      [
        "react-native-app-auth",
        {
          "redirectUrls": ["com.yourapp.scheme://oauth"]
        }
      ],
      [
        "expo-build-properties",
        {
          "ios": {
            "enableSceneSupport": true
          }
        }
      ]
    ]
  }
}
```

The SDK 57 scene delegate then forwards URLs to Expo's AppDelegate, which passes them to the library's AppDelegate subscriber.

:::

## 3. Generate the native projects

```bash
npx expo prebuild --clean
```

The plugin:

- **iOS:** adds the URL schemes to `Info.plist`. It does not change `AppDelegate.swift`. Expo autolinking installs the library's `ExpoAdapterRNAppAuth` pod, whose AppDelegate subscriber receives redirect URLs and universal links from Expo's AppDelegate and scene delegate.
- **Android:** sets the `appAuthRedirectScheme` manifest placeholder in `android/app/build.gradle`, and adds any later schemes to `AndroidManifest.xml`. `MainActivity` needs no changes.

Use `--clean` whenever you change the plugin's options or upgrade the library, so the plugin starts from fresh native projects.

## 4. Sign in

```ts
import { authorize } from 'react-native-app-auth';
import type { AuthConfiguration } from 'react-native-app-auth';

const config: AuthConfiguration = {
  issuer: 'https://your-oauth-provider.com',
  clientId: 'your-client-id',
  redirectUrl: 'com.yourapp.scheme://oauth', // the first entry of redirectUrls
  scopes: ['openid', 'profile', 'email'],
};

try {
  const result = await authorize(config);
  console.log('Access token:', result.accessToken);
} catch (error) {
  console.error('Auth error:', error);
}
```

:::info[Android: resume an interrupted sign-in]

Also call [`resumePendingAuthorize()`](./authorization#resuming-an-interrupted-sign-in-android) at startup, before any `authorize()` and with the same config. It finishes a sign-in that was interrupted when Android stopped your app's process.

:::

## Check the result

After `expo prebuild`, you can check what the plugin wrote.

`ios/<YourApp>/Info.plist` has your scheme:

```xml
<key>CFBundleURLTypes</key>
<array>
  <dict>
    <key>CFBundleURLName</key>
    <string>$(PRODUCT_BUNDLE_IDENTIFIER)</string>
    <key>CFBundleURLSchemes</key>
    <array>
      <string>com.yourapp.scheme</string>
    </array>
  </dict>
</array>
```

`android/app/build.gradle` has the placeholder:

```gradle
android {
  defaultConfig {
    manifestPlaceholders.appAuthRedirectScheme = 'com.yourapp.scheme'
  }
}
```

The plugin adds this line after your existing placeholders and keeps them.

## Example app

[`examples/expo-cng/`](https://github.com/FormidableLabs/react-native-app-auth/tree/main/examples/expo-cng) is a working Expo app with the plugin, in TypeScript, signing in to Duende IdentityServer's demo server.

## Platform notes

**iOS**

- **`Linking` also gets the redirect on SDK 58.** With `iosCustomBrowser`, JavaScript's `Linking` also receives the OAuth redirect URL that the library has already handled, because Expo's scene forwarding ignores the subscriber's answer. If you handle deep links in JavaScript (Expo Router, React Navigation linking, or your own `Linking` listener), ignore the redirect URL there. The default iOS browser does not send the redirect to `Linking`.
- **Customized AppDelegate.** If your `AppDelegate.swift` overrides `application(_:open:options:)` or `application(_:continue:restorationHandler:)`, call `super` there, so Expo passes the URL on to its AppDelegate subscribers.
- **Upgrade from 9.0 or earlier.** Run `npx expo prebuild --clean` to remove the changes that the earlier plugin made to `AppDelegate.swift` and the bridging header.

**Android**

- Nothing to add by hand: the library opens the browser from its own activity and receives the redirect in its own redirect activity. The redirect never reaches `Linking`.

## Troubleshooting

### "Package 'react-native-app-auth' does not contain a valid config plugin"

1. Check that `react-native-app-auth` is in your app's own `dependencies`.
2. Check that the app uses Expo SDK 57 or later. Without `expo`, the plugin fails with an error that names SDK 57.
3. Run `npx expo prebuild --clean`.

### "react-native-app-auth needs a scheme in the first entry of redirectUrls"

The plugin found no redirect scheme. Add `redirectUrls` to the plugin's options, spelled as shown in [Add the plugin](#2-add-the-plugin). An entry `"react-native-app-auth"` without options gives this error too.

### `iosCustomBrowser` rejects with `configuration_error` on iOS

The message names the `ExpoAdapterRNAppAuth` pod: the app has no redirect forwarding. Check that `ios/Podfile.lock` lists `ExpoAdapterRNAppAuth`. If not, run `npx expo prebuild --clean`, which runs `pod install`.

### Moving from a manual setup

1. Remove the URL scheme you added by hand to `Info.plist` and `build.gradle`.
2. Remove your own AppDelegate changes for this library. The library's Expo AppDelegate subscriber receives the redirect URLs.
3. Add the plugin to `app.json`.
4. Run `npx expo prebuild --clean`.

## Limits

- Expo SDK 57 or later. For Expo SDK 56 or earlier, use the 8.x release line. 9.x has the same minimums as 10.0.
- Development builds only. Expo Go is not supported, because sign-in needs native configuration.
- The plugin registers custom redirect schemes only. It refuses a first redirect URL with an `http` or `https` scheme, or with none, skips later `http` and `https` URLs, and refuses a later URL without a valid scheme. For an https redirect on Android, see [Manual setup](./manual-setup#several-schemes-or-an-https-app-links-redirect); in an Expo app that means writing your own config plugin.
