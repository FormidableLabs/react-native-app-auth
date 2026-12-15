---
sidebar_position: 1
---

# Configuration

You pass one configuration object to `authorize`, `refresh` and `prefetchConfiguration`. [`logout`](./logout) and [`revoke`](./revoke) take a smaller config with the same field names, and [`register`](./register) has its own.

```ts
import { authorize } from 'react-native-app-auth';
import type { AuthConfiguration } from 'react-native-app-auth';

const config: AuthConfiguration = {
  issuer: '<YOUR_ISSUER_URL>',
  clientId: '<YOUR_CLIENT_ID>',
  redirectUrl: '<YOUR_REDIRECT_URL>',
  scopes: ['openid', 'profile'],
};

const result = await authorize(config);
```

See the [provider examples](../category/providers) for real values.

In TypeScript, declare a config as `AuthConfiguration`. A config with `skipCodeExchange: true` is a `CodeAuthConfiguration`, and one whose flag is only known at runtime is an `AnyAuthConfiguration`. The type decides what `authorize` returns (see [Authorization](./authorization#result)).

Each call keeps its own options. Headers, the timeout, the insecure flag, the client secret and `clientAuthMethod` apply only to the call you pass them to, even while other calls run.

## Required

- **clientId** - (`string`) your client ID at the provider.
- **redirectUrl** - (`string`) the URL the provider sends the user back to. Its scheme must be registered in your app (see [Expo setup](./expo-setup) or [Manual setup](./manual-setup)). Some [providers](../category/providers) need a trailing slash.
- **scopes** - (`string[]`) the scopes to request, for example `['openid', 'profile', 'offline_access']`. Pass `[]` if your provider ignores scopes.
- **issuer** or **serviceConfiguration** - at least one of them; see below.

## Provider endpoints

- **issuer** - (`string`) the base URL of the provider. The library fetches the endpoints from its [OpenID Connect discovery document](https://openid.net/specs/openid-connect-discovery-1_0.html). Required when there is no `serviceConfiguration`.
- **serviceConfiguration** - (`object`) the endpoints, for providers without discovery, or to save the discovery request. Required when there is no `issuer`.
  - **authorizationEndpoint** - (`string`) Required. The full URL of the authorization endpoint.
  - **tokenEndpoint** - (`string`) Required. The full URL of the token endpoint.
  - **revocationEndpoint** - (`string`) the full URL of the revocation endpoint. Needed for [`revoke`](./revoke) when there is no `issuer`.
  - **registrationEndpoint** - (`string`) the full URL of the registration endpoint. Needed for [`register`](./register) when there is no `issuer`.
  - **endSessionEndpoint** - (`string`) the full URL of the end-session endpoint. Needed for [`logout`](./logout) when there is no `issuer`.

With `serviceConfiguration`, the authorization response's `iss` parameter is not checked: there is no discovered issuer to compare it with. See [the `iss` check](./authorization#the-iss-check).

## Request options

- **clientSecret** - (`string`) the client secret, for providers that require one. Read [client secrets](../client-secrets) first.
- **clientAuthMethod** - (`'basic' | 'post'`, default `'basic'`) how the client secret reaches the token endpoint, for the code exchange and for refresh. `basic` sends it in an HTTP Basic `Authorization` header (`client_secret_basic`); `post` sends it in the request body (`client_secret_post`). Any other value rejects with `configuration_error` before any request.
- **additionalParameters** - (`{ [name: string]: string }`) extra parameters for the authorization request. Values must be strings. For example, `{ prompt: 'login' }` adds `prompt=login`, and `{ prompt: 'login consent' }` asks for both. `refresh` sends them with the refresh request, on both platforms.
  If you pass your own `state` in `additionalParameters`, the library uses it to tell sign-ins apart, so it
  must be different, unguessable and URL-safe every time. A redirect carrying an older `state` is ignored.
  `authorize` rejects `client_id`, `redirect_uri`, `response_type`, `scope`, `code_challenge` and `code_challenge_method` here: the library sends them from the config.
  `claims` must be a JSON object as a string, such as `JSON.stringify({ id_token: { acr: null } })`. `authorize` rejects any other `claims` value with `configuration_error`, on both platforms.
- **useNonce** - (`boolean`, default `true`) sends a `nonce`. Set `false` for providers that reject it. To choose the nonce yourself, pass it as `additionalParameters.nonce`.
- **usePKCE** - (`boolean`, default `true`) sends a PKCE code challenge. Set `false` for providers that reject it.
- **skipCodeExchange** - (`boolean`, default `false`) returns the authorization code instead of exchanging it for tokens, for apps that exchange the code on their own server.

:::warning[A client secret in your app is not secret]

Anyone can extract a `clientSecret` from the app binary. Read [client secrets](../client-secrets) for safer options.

:::

## Network options

- **customHeaders** - (`object`) headers for the requests to one kind of endpoint:
  - **authorize** - (`{ [name: string]: string }`) requests made before the browser opens, such as discovery.
  - **token** - (`{ [name: string]: string }`) token requests: the code exchange and refresh. Discovery for `refresh` does not get them.
  - **register** - (`{ [name: string]: string }`) registration requests. Discovery for `register` does not get them.
- **additionalHeaders** - (`{ [name: string]: string }`) headers for every request the call makes. When both options set the same header, `customHeaders` wins.
- Header names must be HTTP tokens (letters, digits and ``!#$%&'*+-.^_`|~``), and values must not contain control characters other than tab. Otherwise the call rejects with `configuration_error` (see [Errors](./errors)) before it sends any request.
- Requests do not follow HTTP redirects on either platform, so headers and credentials never go to another address. A 3xx response fails the call; for [`revoke`](./revoke) it rejects with `revoke_failed`. If your provider redirects an endpoint (for example to add a trailing slash), configure the final URL, such as `serviceConfiguration.revocationEndpoint` for `revoke`.
- **connectionTimeoutSeconds** - (`number`) the request timeout in seconds. Must be a finite number greater than 0. Otherwise, for example `0` or a negative number, the call rejects with `configuration_error` before it sends any request. When absent, the platform default applies: 60 seconds on iOS, 15 seconds on Android. [`revoke`](./revoke) defaults to 15 seconds on both platforms.
- **dangerouslyAllowInsecureHttpRequests** - (`boolean`, default `false`) allows plain `http://` URLs, for testing against a local server, on both platforms. Without it, a request to an `http://` URL fails before it is sent: discovery of an `http://` issuer rejects with `service_configuration_fetch_error`, and an `http://` endpoint in `serviceConfiguration` rejects with the call's own code (`token_exchange_failed`, `token_refresh_failed` or `registration_failed`). Schemes other than `http` and `https` always fail. The check covers the requests the library sends: discovery, the code exchange, refresh, registration and [`revoke`](./revoke). It also covers the pages the browser opens, `authorizationEndpoint` and `endSessionEndpoint`, configured or discovered: an `http://` page rejects authorize or logout with `configuration_error` before the browser opens, with no exception for `localhost`. Custom-scheme redirect URLs are not affected. The flag does not relax TLS: `https://` URLs are always verified. On iOS, App Transport Security still applies: also add an [`NSExceptionAllowsInsecureHTTPLoads`](https://developer.apple.com/documentation/bundleresources/information-property-list/nsapptransportsecurity) exception for the host. On Android, for a development server with a self-signed certificate, use a [network security config](https://developer.android.com/privacy-and-security/security-config).

:::danger[Never ship `dangerouslyAllowInsecureHttpRequests`]

On plain `http://`, anyone on the network can read and change the requests, including codes and tokens. Use the flag only against a local test server.

:::

## Platform differences

These options and behaviours apply to one platform only.

**Android**

- **warmAndPrefetchChrome** - (`boolean`, default `false`) lets [`prefetchConfiguration`](./prefetch) also warm up the browser.
- The authorize call's `additionalParameters` are also sent with the code exchange, except `display`, `login_hint`, `prompt`, `state`, `nonce`, `ui_locales`, `response_mode`, `claims` and `claims_locales`, which go to the browser only.
- The browser options are in [Android browser options](#android-browser-options) below.

**iOS**

- **iosCustomBrowser** - (`'safari' | 'chrome' | 'opera' | 'firefox'`) opens the sign-in in that browser app instead of `ASWebAuthenticationSession`. It needs the [URL forwarding setup](./manual-setup#define-openurl-callback-in-appdelegate) (in an Expo app, the library's Expo AppDelegate subscriber does this), and for Chrome, Opera and Firefox an `LSApplicationQueriesSchemes` entry ([custom browsers](./manual-setup#custom-browsers)). Any other name rejects with `configuration_error`. Android treats an unknown name in `androidAllowCustomBrowsers` differently: it skips it.
- **iosPrefersEphemeralSession** - (`boolean`, default `false`) asks for a private browser session that shares no cookies with Safari.
- The authorize call's `additionalParameters` are not sent with the code exchange, and there is no option for exchange-only parameters.
- AppAuth-iOS uses a process-wide URL session while it sets up a request, so another AppAuth client in the app can pick up this library's session and its headers; if the app has a second AppAuth client, keep sensitive values out of `customHeaders` and `additionalHeaders`.

## Android browser options

- **androidUseAuthTab** - (`boolean`, default `true`) opens sign-in and logout in an [Auth Tab](https://developer.chrome.com/docs/android/custom-tabs/guide-auth-tab) when the browser supports one (Chrome 137 or later), and in a Custom Tab otherwise. `false` always uses a Custom Tab.
- **androidTrustedWebActivity** - (`boolean`, default `false`) opens sign-in as a [Trusted Web Activity](https://developer.chrome.com/docs/android/trusted-web-activity/). Only a Custom Tab can be one, so `true` keeps sign-in on Custom Tabs even where the Auth Tab is supported. Logout has no Trusted Web Activity option.
- **androidPrefersEphemeralSession** - (`boolean`, default `false`) asks the browser for a private session when it supports one.
- **androidAllowCustomBrowsers** - (`string[]`) which browsers the library may use. When absent or empty, any browser. Otherwise only an installed browser that matches one of these names:

  - `chromeCustomTab`, `firefoxCustomTab`, `samsungCustomTab`: that browser in a Custom Tab (or an Auth Tab, where supported).
  - `chrome`, `firefox`, `samsung`: that browser as a full app, with no tab, no Auth Tab and no warm-up.

  Unknown names are skipped. If no installed browser matches, the call rejects with `browser_not_found`.

Every browser path needs the redirect activity described in [Android setup](./manual-setup#android-setup). The library checks for it before it opens a browser.
