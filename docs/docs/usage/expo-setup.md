---
sidebar_position: 1
---

# Expo Setup

React Native App Auth provides seamless integration with Expo through our config plugin, supporting **Expo SDK 57+** with Continuous Native Generation (CNG).

## Prerequisites

- Expo SDK 57 or later
- CNG workflow (not Expo Go)
- `expo prebuild` capability

The config plugin loads `@expo/config-plugins` through your app's `expo` package, which is an optional peer dependency (`expo >=57`) of this library. That also works with isolated installs such as pnpm.

## Quick Start

### 1. Install the Library

```bash
npm install react-native-app-auth
# or
yarn add react-native-app-auth
```

### 2. Configure the Plugin

Add the plugin to your `app.json` or `app.config.js`:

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

**Configuration Options:**

- `redirectUrls` (required): Array of OAuth redirect URLs for your app
  - The URL scheme (before `://`) of the **first** URL is configured for both iOS and Android. Later entries are not registered, so put the redirect URL your app uses first
  - Example: `"com.myapp://oauth"` → scheme is `com.myapp`

#### iOS scenes on SDK 57

SDK 58 apps need nothing more. On SDK 57, an app that uses iOS scenes also needs `expo-build-properties` with `enableSceneSupport`:

```bash
npx expo install expo-build-properties
```

Keep `react-native-app-auth` **before** `expo-build-properties` in the plugins array. The reverse order can cause the scene transformation to fail during prebuild.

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

The SDK 57 scene delegate forwards URL callbacks to the patched AppDelegate. `enableSceneSupport` is not needed for this library on SDK 58.

### 3. Generate Native Projects

Run prebuild to generate iOS and Android projects with OAuth configuration:

```bash
npx expo prebuild --clean
```

This automatically:

- **iOS**: adds the URL scheme to `Info.plist`, configures the bridging header, and makes the AppDelegate offer redirect URLs to the library (it patches the existing URL methods on SDK 57 and adds them on SDK 58)
- **Android**: sets the `appAuthRedirectScheme` manifest placeholder in `build.gradle`

Android needs no `MainActivity` changes: the library owns the browser step and keeps the result for `resumePendingAuthorize()`. Call that method at startup, before any `authorize()` and with the same token-exchange options, to recover a browser flow after Android recreates the application process.

### 4. Use the Library

```typescript
import { authorize } from 'react-native-app-auth';
import type { AuthConfiguration } from 'react-native-app-auth';

const config: AuthConfiguration = {
  issuer: 'https://your-oauth-provider.com',
  clientId: 'your-client-id',
  redirectUrl: 'com.yourapp.scheme://oauth', // Must match app.json
  scopes: ['openid', 'profile', 'email'],
};

// Perform authentication
try {
  const result = await authorize(config);
  console.log('Access token:', result.accessToken);
} catch (error) {
  console.error('Auth error:', error);
}
```

## Validation

After running `expo prebuild`, verify the configuration was applied correctly:

### iOS Configuration

Check that your URL scheme was added to `ios/YourApp/Info.plist`:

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

### Android Configuration

Check that the manifest placeholder was added to `android/app/build.gradle`:

```gradle
android {
  defaultConfig {
    manifestPlaceholders.appAuthRedirectScheme = 'com.yourapp.scheme'
  }
}
```

The plugin sets this key after existing placeholder configuration, preserving
unrelated entries, map expressions, and additive assignments.

## TypeScript Support

The plugin is built with TypeScript and provides full type safety. Import types as needed:

```typescript
import type {
  AuthConfiguration,
  AuthorizeTokenResult,
  RefreshResult,
} from 'react-native-app-auth';
```

## Example App

Check out our working example in [`examples/expo-cng/`](https://github.com/FormidableLabs/react-native-app-auth/tree/main/examples/expo-cng) which demonstrates:

- Complete TypeScript implementation
- Expo config plugin setup
- OAuth flow with Duende IdentityServer demo
- Native project generation validation

## Troubleshooting

### Plugin Not Found

If you see "Package 'react-native-app-auth' does not contain a valid config plugin":

1. Ensure you're using the latest version of the library
2. Clear your cache: `npx expo install --fix`
3. Try `npx expo prebuild --clean` to regenerate projects

### URL Scheme Conflicts

If you have React Navigation deep linking, ensure your OAuth scheme is different:

```json
{
  "expo": {
    "plugins": [["react-native-app-auth", { "redirectUrls": ["com.myapp.auth://oauth"] }]]
  }
}
```

The scheme should also be one that no other app registers. On Android, if another app on the device uses the same scheme, Android can show a chooser when the redirect comes back, and the user may pick the wrong app. Your application ID (`com.mycompany.myapp`) is a safe choice.

## Deep links on SDK 58

On SDK 58, with `iosCustomBrowser`, JavaScript's `Linking` also receives the OAuth redirect URL that the library has already handled, because Expo's scene forwarding ignores the AppDelegate's answer. If you handle deep links in JavaScript (Expo Router, React Navigation linking, or your own `Linking` listener), ignore the redirect URI there. The default browser on iOS, and Android, do not send the redirect to `Linking`.

## Customized AppDelegate

If the plugin cannot safely place its code in your `AppDelegate.swift` (for example when another plugin has rewritten it with multi-line or raw string literals, or a method it needs to patch has an unusual shape), prebuild stops with an `AppDelegatePatchError`. The error names the methods to change; add the code from the [manual setup](./manual-setup#define-openurl-callback-in-appdelegate) by hand. The plugin never adds a second copy of a method your AppDelegate already has: it patches the existing one.

## Migration from Manual Setup

If you're migrating from manual iOS/Android setup:

1. Remove manual URL scheme configurations from `Info.plist` and `build.gradle`
2. Remove manual AppDelegate modifications (the plugin handles this automatically for Expo SDK 57+)
3. Add the plugin configuration to `app.json`
4. Run `npx expo prebuild --clean`

## Limitations

- **Expo SDK 57+ only**: Earlier SDKs need the 8.x release line
- **CNG workflow only**: Expo Go is not supported (OAuth requires native configuration)
- **First-party providers**: Some OAuth providers may require additional native configuration

For advanced use cases or non-Expo projects, see the [Manual Setup Guide](./manual-setup).

Upgrading from 9.x? Run `npx expo prebuild --clean` after upgrading: 9.x patched `MainActivity`, which 10.0 no longer needs. A leftover patch is harmless. See the [migration guide](../migrating-to-v10).
