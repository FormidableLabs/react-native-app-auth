---
sidebar_position: 1
slug: /
---

# Introduction

:::info[Upgrading from 9.x?]

Read the [migration guide](./migrating-to-v10). It lists every change an app can notice in 10.0, and what to do.

:::

react-native-app-auth signs users in to any OAuth 2.0 or OpenID Connect provider from a React Native or Expo app. It wraps [AppAuth-iOS](https://github.com/openid/AppAuth-iOS) and [AppAuth-Android](https://github.com/openid/AppAuth-Android), which open the sign-in page in the system browser and use PKCE by default.

## Requirements

- React Native 0.86 or later
- iOS 15.1 or later, Android API 24 or later
- Expo: SDK 57 or later, with a development build. Expo Go does not include this native module.

React Native 0.85 or earlier, or Expo SDK 56 or earlier: use the 8.x release line. 9.x has the same minimums as 10.0.

## Install

```sh
npm install react-native-app-auth
```

Or, with Yarn:

```sh
yarn add react-native-app-auth
```

Then set up the native projects:

- **Expo:** add the config plugin and run `npx expo prebuild`. See [Expo setup](./usage/expo-setup).
- **React Native without Expo:** run `pod install` (or set up Swift Package Manager), then register your redirect URL scheme on iOS and Android. See [Manual setup](./usage/manual-setup).

## Sign in

```ts
import { authorize } from 'react-native-app-auth';
import type { AuthConfiguration } from 'react-native-app-auth';

const config: AuthConfiguration = {
  issuer: '<YOUR_ISSUER_URL>',
  clientId: '<YOUR_CLIENT_ID>',
  redirectUrl: '<YOUR_REDIRECT_URL>',
  scopes: ['openid', 'profile'],
};

try {
  const result = await authorize(config);
  // result.accessToken is always there.
  // idToken, refreshToken and accessTokenExpirationDate are there when the provider returned them.
} catch (error) {
  console.log(error);
}
```

Next steps:

- [Configuration](./usage/config): every option.
- [Authorization](./usage/authorization): the result, cancelling, and Android recovery.
- [Providers](./category/providers): example configs for common providers.
- [Token storage](./token-storage): where to keep the tokens.
