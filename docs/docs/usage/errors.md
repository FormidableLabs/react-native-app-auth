---
sidebar_position: 8
---

# Errors

A rejected call rejects with an `Error` that has:

- **code** - (`string`) one of the codes below, or an error code from your provider
- **message** - (`string`) a description of what went wrong
- **nativeError** - (`string`, optional) the underlying platform error, when there is one. It never holds the provider's response body: on iOS an HTTP error gives `HTTP status <code>`; on Android a token request answered with an HTTP error that is not an OAuth error response gives `HTTP status <code>`, and a reply that is not JSON gives `The response is not valid JSON`

Use `isAppAuthError` to narrow a caught value in TypeScript:

```ts
import { authorize, isAppAuthError } from 'react-native-app-auth';

try {
  await authorize(config);
} catch (error) {
  if (isAppAuthError(error) && error.code === 'user_cancelled') {
    // the user closed the browser
  }
}
```

:::note[Every error rejects]

No call throws synchronously: every error, also a configuration error found in JavaScript, rejects the returned promise. Use `await` in a `try`/`catch`, or `.catch()`. The library checks your arguments in JavaScript before it calls native code; a missing or malformed argument, for example no `clientId`, rejects with `configuration_error` before any network or browser step. Do not match on its message: most start with `Config error:`, but some start with `Please`.

:::

## Codes

Provider errors:

- OAuth authorization [error codes](https://tools.ietf.org/html/rfc6749#section-4.1.2.1), and the OpenID Connect codes `login_required`, `interaction_required`, `consent_required` and `account_selection_required` (common with `prompt: 'none'`)
- OAuth access token [error codes](https://tools.ietf.org/html/rfc6749#section-5.2)
- OpenID Connect registration [error codes](https://openid.net/specs/openid-connect-registration-1_0.html#RegistrationError)

The provider's `error` value becomes the code as it is, so any string your provider returns can appear, for example `mfa_required`. It counts only from a response whose `state` matches the request and, for `authorize`, that passes the [`iss` check](./authorization#the-iss-check). Otherwise the call rejects with that check's code (`authentication_error`, or `end_session_failed` for logout), because such a response does not come from your request. In TypeScript, `code` is `ErrorCode | (string & {})`: the `ErrorCode` union lists the codes the library knows, so your editor suggests them, and comparing with any other string compiles.

Library errors:

- `service_configuration_fetch_error` - could not fetch the discovery document, including an `http://` issuer without `dangerouslyAllowInsecureHttpRequests`. An `http://` endpoint in `serviceConfiguration` without the flag fails with the call's own code instead (`token_exchange_failed`, `token_refresh_failed` or `registration_failed`)
- `authentication_failed` - the authorization could not start or failed without a provider error, for example no window to present the sign-in on
- `authentication_error` - the authorization response failed a check: a missing or mismatched `state`, a failed [`iss` check](./authorization#the-iss-check), or on Android an Auth Tab verification failure or timeout (for logout, that is `end_session_failed`)
- `token_exchange_failed` - could not exchange the authorization code, including an ID token that failed validation
- `token_refresh_failed` - could not exchange the refresh token for new tokens
- `registration_failed` - could not register
- `end_session_failed` - the logout failed
- `browser_not_found` - Android: no browser allowed by `androidAllowCustomBrowsers` is installed. iOS: the `iosCustomBrowser` is not installed, or its scheme is missing from `LSApplicationQueriesSchemes`
- `configuration_error` - the configuration is invalid, found before any network or browser step. In JavaScript: a missing configuration, a missing or malformed argument, a bad header or timeout, an unknown `clientAuthMethod`, a reserved `additionalParameters` key. In the native module: a value of the wrong type, a missing redirect receiver on Android, for `iosCustomBrowser`, neither the AppDelegate setup nor (in an Expo app) the `ExpoAdapterRNAppAuth` pod, a malformed `serviceConfiguration` endpoint URL, or an `authorizationEndpoint` or `endSessionEndpoint` that is not `https://` without `dangerouslyAllowInsecureHttpRequests` (configured or discovered; it rejects before the browser opens). It is also the code when the native module is not linked (Jest, web, Expo Go); on platforms other than Android, `prefetchConfiguration` and `resumePendingAuthorize` then still resolve `false` and `null`. [`revoke`](./revoke) also rejects with it before sending anything: for a configured plain `http://` issuer or revocation endpoint without `dangerouslyAllowInsecureHttpRequests`, or for any scheme other than `http` and `https`
- `authentication_in_progress` - an authorize or logout is already in flight
- `user_cancelled` - the user closed the sign-in or logout browser, or, with `iosCustomBrowser`, came back to the app without finishing ([custom browsers](./manual-setup#custom-browsers))
- `flow_cancelled` - your app cancelled the flow with [`cancel()`](./authorization#cancelling-a-flow)
- `revoke_failed` - [`revoke`](./revoke#result) got a status other than 2xx from the revocation endpoint (a 3xx too: `revoke` follows no redirect, so put the final URL in `serviceConfiguration.revocationEndpoint`), could not send the request, timed out, or was given a plain `http://` endpoint by discovery without `dangerouslyAllowInsecureHttpRequests`
- `run_time_exception` - Android only: an unexpected native error
