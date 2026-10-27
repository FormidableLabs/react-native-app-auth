---
sidebar_position: 1
slug: /
---

# Introduction

This version requires React Native 0.86+, iOS 15.1+, and Android API 24+. Expo applications require SDK 57+ and a development build; Expo Go does not include this native module. Use the 8.x release line for older applications.

Upgrading from 9.x? Read the [migration guide](./migrating-to-v10).

Get started by installing the dependencies in your application

```sh
yarn add react-native-app-auth
```

Or

```sh
npm install react-native-app-auth --save
```

## Usage

```javascript
import { authorize } from 'react-native-app-auth';

// base config
const config = {
  issuer: '<YOUR_ISSUER_URL>',
  clientId: '<YOUR_CLIENT_ID>',
  redirectUrl: '<YOUR_REDIRECT_URL>',
  scopes: ['<YOUR_SCOPE_ARRAY>'],
};

// use the client to make the auth request and receive the authState
try {
  const result = await authorize(config);
  // result includes accessToken, and idToken, refreshToken and accessTokenExpirationDate
  // when the provider returned them
} catch (error) {
  console.log(error);
}
```

## Expo Setup (SDK 57+)

If you're using **Expo with Continuous Native Generation (CNG)**, add the config plugin to your app config:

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

Then run `npx expo prebuild` to generate your iOS and Android projects with the redirect configuration. SDK 57 apps that use iOS scenes need one more plugin.

**📖 [Complete Expo Setup Guide →](./usage/expo-setup)**

## Manual Setup

For React Native apps without Expo, set up both platforms by hand:

- **iOS**: run `pod install`, register the redirect URL scheme in `Info.plist`, and, for custom browsers or universal-link redirects, forward redirect URLs from your `SceneDelegate` or `AppDelegate`.
- **Android**: set the `appAuthRedirectScheme` manifest placeholder, or declare the library's redirect activity for several schemes or an https redirect. `MainActivity` needs no changes.

**📖 [Manual Setup Guide →](./usage/manual-setup)**
