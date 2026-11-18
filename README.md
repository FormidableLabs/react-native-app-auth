<a href="https://commerce.nearform.com/open-source/" target="_blank">
  <img alt="React Native App Auth" src="https://oss.nearform.com/api/banner?text=react+native+app+auth" />
</a>
<p align="center">
  <strong>Sign in with OAuth 2.0 and OpenID Connect from React Native, using AppAuth</strong>
  <br><br>

[![npm package version](https://badge.fury.io/js/react-native-app-auth.svg)](https://badge.fury.io/js/react-native-app-auth)
[![Maintenance Status][maintenance-image]](#maintenance-status)
![Workflow Status](https://github.com/FormidableLabs/react-native-app-auth/actions/workflows/main.yml/badge.svg?branch=main)

</p>

> [!IMPORTANT]
> Upgrading from 9.x to 10.0? Read the [migration guide](./docs/docs/migrating-to-v10.md). It lists every change an app can notice, and what to do.

react-native-app-auth signs users in to any OAuth 2.0 or OpenID Connect provider from bare React Native and Expo apps. It is a bridge to [AppAuth-iOS](https://github.com/openid/AppAuth-iOS) and [AppAuth-Android](https://github.com/openid/AppAuth-Android), which do the protocol work natively, including PKCE and ID token validation, with the same rules on both platforms.

- Sign-in uses the [Authorization Code flow](https://oauth.net/2/grant-types/authorization-code/) with PKCE. Refresh, revoke, logout and dynamic client registration are included.
- On Android, sign-in opens in Chrome's Auth Tab and falls back to Custom Tabs. A sign-in interrupted by process death can be resumed. `MainActivity` needs no changes.
- On iOS, sign-in opens in `ASWebAuthenticationSession`. URL forwarding in your app is only needed for external browsers and universal-link redirects.
- An Expo config plugin sets up both platforms.

**Full documentation: [commerce.nearform.com/open-source/react-native-app-auth](https://commerce.nearform.com/open-source/react-native-app-auth/)**

## Requirements

React Native 0.86+, iOS 15.1+, Android API 24+. Expo SDK 57+ with a development build (not Expo Go). React Native 0.85 or earlier, or Expo SDK 56 or earlier: use the 8.x release line. 9.x has the same minimums as 10.0.

## Quick start

```sh
npm install react-native-app-auth
```

Set up the native projects with the [Expo setup](./docs/docs/setup/expo-setup.md) or the [manual setup](./docs/docs/setup/manual-setup.md), then:

```ts
import { authorize } from 'react-native-app-auth';

const result = await authorize({
  issuer: '<YOUR_ISSUER_URL>',
  clientId: '<YOUR_CLIENT_ID>',
  redirectUrl: '<YOUR_REDIRECT_URL>',
  scopes: ['openid', 'profile'],
});
```

## Tested OpenID Connect providers

These providers support [discovery](https://openid.net/specs/openid-connect-discovery-1_0.html), so an `issuer` is enough. For a provider not listed here, start with [Any OpenID Connect provider](https://github.com/FormidableLabs/react-native-app-auth/blob/main/docs/docs/providers/generic-oidc.md).

- [Duende IdentityServer and IdentityServer4](https://duendesoftware.com/products/identityserver) ([example configuration](https://commerce.nearform.com/open-source/react-native-app-auth/docs/providers/identity-server-4))
- [FusionAuth](https://fusionauth.io) ([example configuration](https://commerce.nearform.com/open-source/react-native-app-auth/docs/providers/fusionauth))
- [Google](https://developers.google.com/identity/protocols/OAuth2) ([example configuration](https://commerce.nearform.com/open-source/react-native-app-auth/docs/providers/google))
- [Okta](https://developer.okta.com) ([example configuration](https://commerce.nearform.com/open-source/react-native-app-auth/docs/providers/okta))
- [Keycloak](https://www.keycloak.org/) ([example configuration](https://commerce.nearform.com/open-source/react-native-app-auth/docs/providers/keycloak))
- [Microsoft Entra ID](https://learn.microsoft.com/en-us/entra/identity-platform/v2-protocols-oidc) ([example configuration](https://commerce.nearform.com/open-source/react-native-app-auth/docs/providers/microsoft-entra-id))
- [Azure Active Directory](https://docs.microsoft.com/en-us/azure/active-directory) ([example configuration](https://commerce.nearform.com/open-source/react-native-app-auth/docs/providers/azure-active-directory))
- [Azure AD B2C](https://docs.microsoft.com/en-us/azure/active-directory-b2c/openid-connect) ([example configuration](https://commerce.nearform.com/open-source/react-native-app-auth/docs/providers/azure-active-directory-b2c))
- [AWS Cognito](https://aws.amazon.com/cognito/) ([example configuration](https://commerce.nearform.com/open-source/react-native-app-auth/docs/providers/aws-cognito))
- [Asgardeo](https://asgardeo.io) ([example configuration](https://commerce.nearform.com/open-source/react-native-app-auth/docs/providers/asgardeo))

## Tested OAuth 2.0 providers

These providers have no discovery, so you configure the authorization and token endpoints yourself.

- [Uber](https://developer.uber.com/docs/deliveries/guides/three-legged-oauth.md) ([example configuration](https://commerce.nearform.com/open-source/react-native-app-auth/docs/providers/uber))
- [Fitbit](https://dev.fitbit.com/build/reference/web-api/oauth2/) ([example configuration](https://commerce.nearform.com/open-source/react-native-app-auth/docs/providers/fitbit))
- [Dropbox](https://www.dropbox.com/developers/reference/oauth-guide) ([example configuration](https://commerce.nearform.com/open-source/react-native-app-auth/docs/providers/dropbox))
- [Reddit](https://github.com/reddit-archive/reddit/wiki/oauth2) ([example configuration](https://commerce.nearform.com/open-source/react-native-app-auth/docs/providers/reddit))
- [Coinbase](https://developers.coinbase.com/docs/wallet/coinbase-connect/integrating) ([example configuration](https://commerce.nearform.com/open-source/react-native-app-auth/docs/providers/coinbase))
- [GitHub](https://developer.github.com/apps/building-oauth-apps/authorizing-oauth-apps/) ([example configuration](https://commerce.nearform.com/open-source/react-native-app-auth/docs/providers/github))
- [Slack](https://api.slack.com/authentication/oauth-v2) ([example configuration](https://commerce.nearform.com/open-source/react-native-app-auth/docs/providers/slack))
- [Strava](https://developers.strava.com/docs/authentication) ([example configuration](https://commerce.nearform.com/open-source/react-native-app-auth/docs/providers/strava))
- [Spotify](https://developer.spotify.com/documentation/general/guides/authorization-guide/) ([example configuration](https://commerce.nearform.com/open-source/react-native-app-auth/docs/providers/spotify))
- [Unsplash](https://unsplash.com/documentation) ([example configuration](https://commerce.nearform.com/open-source/react-native-app-auth/docs/providers/unsplash))

## Why AppAuth

AppAuth follows [RFC 8252, OAuth 2.0 for Native Apps](https://tools.ietf.org/html/rfc8252): it signs in through the system browser (`ASWebAuthenticationSession` on iOS, the [Auth Tab](https://developer.chrome.com/docs/android/custom-tabs/guide-auth-tab) or [Custom Tabs](https://developer.chrome.com/docs/android/custom-tabs) on Android), never a `WebView`. [Section 8.12 of RFC 8252](https://tools.ietf.org/html/rfc8252#section-8.12) explains why `WebView`s are unsafe for sign-in.

It also uses [PKCE](https://tools.ietf.org/html/rfc7636), which protects the authorization code in apps that cannot keep a secret.

## Contributing

Please see the [contributing guide](./.github/CONTRIBUTING.md). [AGENTS.md](./AGENTS.md) describes the repository layout, the commands and how to verify a change.

To run the demo app, install from the repository root with Yarn 1.22.22 (the demo is a Yarn workspace):

```sh
yarn install --frozen-lockfile
cd examples/demo
(cd ios && pod install)
npx react-native run-ios     # or: npx react-native run-android
```

For Android, start an emulator first.

## Maintenance Status

**Active:** Nearform is actively working on this project, and we expect to continue for work for the foreseeable future. Bug reports, feature requests and pull requests are welcome.

[maintenance-image]: https://img.shields.io/badge/maintenance-active-green.svg
