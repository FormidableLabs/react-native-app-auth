[![React Native App Auth](https://oss.nearform.com/api/banner?text=react+native+app+auth)](https://commerce.nearform.com/open-source/react-native-app-auth/)

# react-native-app-auth

react-native-app-auth signs users in to any OAuth 2.0 or OpenID Connect provider from bare React Native and Expo apps. It is a bridge to [AppAuth-iOS](https://github.com/openid/AppAuth-iOS) and [AppAuth-Android](https://github.com/openid/AppAuth-Android), which do the protocol work natively, including PKCE and ID token validation, with the same rules on both platforms. Refresh, revoke, logout and dynamic client registration are included, and an Expo config plugin sets up both platforms. Upgrading from 9.x? Read the [migration guide](https://github.com/FormidableLabs/react-native-app-auth/blob/main/docs/docs/migrating-to-v10.md).

## Requirements

React Native 0.86+, iOS 15.1+, Android API 24+. Expo SDK 57+ with a development build (not Expo Go). React Native 0.85 or earlier, or Expo SDK 56 or earlier: use the 8.x release line. 9.x has the same minimums as 10.0.

## Install

```sh
npm install react-native-app-auth
```

Set up the native projects with the [Expo setup](https://commerce.nearform.com/open-source/react-native-app-auth/docs/usage/expo-setup) or the [manual setup](https://commerce.nearform.com/open-source/react-native-app-auth/docs/usage/manual-setup), then:

```ts
import { authorize } from 'react-native-app-auth';

const result = await authorize({
  issuer: '<YOUR_ISSUER_URL>',
  clientId: '<YOUR_CLIENT_ID>',
  redirectUrl: '<YOUR_REDIRECT_URL>',
  scopes: ['openid', 'profile'],
});
```

## Links

- [Documentation](https://commerce.nearform.com/open-source/react-native-app-auth/)
- [GitHub repository](https://github.com/FormidableLabs/react-native-app-auth)
- [MIT licence](https://github.com/FormidableLabs/react-native-app-auth/blob/main/LICENSE)
