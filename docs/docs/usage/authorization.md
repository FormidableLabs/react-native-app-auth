---
sidebar_position: 2
---

# Authorization

`authorize` runs the whole sign-in: it opens the provider's page in the browser, receives the redirect, and exchanges the authorization code for tokens. It resolves the tokens, or rejects with an [error](./errors).

```js
import { authorize } from 'react-native-app-auth';

const config = {
  issuer: '<YOUR_ISSUER_URL>',
  clientId: '<YOUR_CLIENT_ID>',
  redirectUrl: '<YOUR_REDIRECT_URL>',
  scopes: ['<YOUR_SCOPES_ARRAY>'],
};

const result = await authorize(config);
```

## Result

By default `authorize` exchanges the authorization code for tokens and resolves an `AuthorizeTokenResult`:

- **accessToken** - (`string`) the access token
- **accessTokenExpirationDate** - (`string`, optional) the token expiration date. Absent when the token response has no `expires_in`. A string that holds only a decimal number, such as `"3600"`, counts as a number on both platforms. Any other `expires_in` value gives no date, except a JSON boolean on iOS, which AppAuth-iOS reads as 0 or 1 second.
- **authorizeAdditionalParameters** - (`{ [name: string]: string }`) additional parameters from the authorization response. Always present; empty when there were none.
- **tokenAdditionalParameters** - (`{ [name: string]: string }`) additional parameters from the token response. Always present; empty when there were none.
- **idToken** - (`string`, optional) the ID token. Absent when the provider returned none, for example without the `openid` scope.
- **refreshToken** - (`string`, optional) the refresh token. Absent when the provider issued none, for example without `offline_access`.
- **tokenType** - (`string`) the token type, for example `Bearer`. `Bearer` when the token response has no `token_type`, or a null or empty one (RFC 6750). A `token_type` that is neither a string nor null rejects with `token_exchange_failed`.
- **scopes** - (`string[]`) the authorization response's `scope` value, split on spaces. It is `[]` when that response has no `scope`, so it is not a reliable list of the scopes the user granted. A comma-separated value stays one element.

A value the provider did not return is left out of the result on both platforms; it is never `""` or `null`. The additional-parameter maps hold strings only: a value that is not a string arrives as JSON text.

`accessToken`, `tokenType` (here and in the [refresh result](./refresh)) and `authorizationCode` are always present. A token response without `access_token` rejects `authorize` with `token_exchange_failed` and `refresh` with `token_refresh_failed`. With `skipCodeExchange: true`, a redirect without `code` rejects with `authentication_failed`. Both platforms behave the same, and `resumePendingAuthorize` applies the same rule.

With `skipCodeExchange: true`, `authorize` resolves an `AuthorizeCodeResult` instead, and your app exchanges the code itself:

- **authorizationCode** - (`string`) the authorization code
- **state** - (`string`) the `state` sent with the request
- **scopes** - (`string[]`) the authorization response's `scope` value, split on spaces, as above
- **additionalParameters** - (`{ [name: string]: string }`) additional parameters from the authorization response. Always present; empty when there were none.
- **codeVerifier** - (`string`, optional) the PKCE code verifier, present when PKCE was used
- **nonce** - (`string`, optional) the nonce sent with the request, present when one was sent (`useNonce`, the default, or `additionalParameters.nonce`). The server that exchanges the code must check that the ID token's `nonce` claim equals it.
- **accessToken**, **accessTokenExpirationDate**, **idToken**, **tokenType** - (optional) only when the provider returned tokens with the authorization response (hybrid flows)

In TypeScript the config type selects the result type:

```ts
import { authorize } from 'react-native-app-auth';
import type { AuthConfiguration, CodeAuthConfiguration, AnyAuthConfiguration } from 'react-native-app-auth';

declare const config: AuthConfiguration;
declare const codeConfig: CodeAuthConfiguration;
declare const anyConfig: AnyAuthConfiguration;

const tokens = await authorize(config); // AuthorizeTokenResult
const code = await authorize(codeConfig); // AuthorizeCodeResult

// A flag known only at runtime gives AuthorizeResult, which you narrow.
const result = await authorize(anyConfig);
if ('authorizationCode' in result) {
  // AuthorizeCodeResult
} else {
  // AuthorizeTokenResult
}
```

## One flow at a time

Only one `authorize` or `logout` runs at a time. Starting another while one is in flight rejects the new call with `authentication_in_progress`, and the first one carries on. Disable the button that starts sign-in while it runs, or call `cancel()` first.

## Cancelling a flow

`cancel()` cancels the `authorize` or `logout` in flight and closes its browser:

```js
import { cancel } from 'react-native-app-auth';

const cancelled = await cancel();
```

- It resolves `true` when a flow was opening or waiting for the browser. That flow then rejects with `flow_cancelled`.
- It resolves `false` when nothing was in flight, or when the authorize had already received the redirect and was exchanging the code. The exchange then completes as usual.
- A redirect that arrives after the cancel is ignored.
- On iOS with `iosCustomBrowser`, your app's JavaScript does not run while the other browser is in front, so `cancel()` can only run once the user is back in your app. With a custom-scheme redirect URL in a scene app, the call already rejects with `user_cancelled` when the user comes back without finishing ([custom browsers](./manual-setup#custom-browsers)).

A user who closes the browser makes the call reject with `user_cancelled`.

## The state parameter

Each sign-in sends its own `state`, and the redirect must carry the same value. A redirect for an earlier sign-in is ignored. A redirect with no `state` rejects the sign-in. Both platforms read the redirect's `state` as form-urlencoded, so `+` is a space.

:::warning[Your own `state`]

If you pass your own `state` in `additionalParameters`, the library uses it to tell sign-ins apart, so it must be different, unguessable and URL-safe every time. A redirect carrying an older `state` is ignored. A reused `state` lets a late redirect of an earlier sign-in complete a newer one.

:::

## The `iss` check

When the configuration comes from discovery, the authorization response's `iss` parameter ([RFC 9207](https://www.rfc-editor.org/rfc/rfc9207)) is checked against the discovered issuer:

- If discovery advertises `authorization_response_iss_parameter_supported`, the response must carry `iss`.
- A response whose `iss` differs from the discovered issuer is rejected.

In both cases the call rejects with `authentication_error` and the code is never exchanged. The check is on by default and has no switch. With an explicit `serviceConfiguration` (no discovery) there is no issuer to compare with, and `iss` is not checked.

## Platform differences

- On Android, the authorize call's `additionalParameters` are also sent with the code exchange, except `display`, `login_hint`, `prompt`, `state`, `nonce`, `ui_locales`, `response_mode`, `claims` and `claims_locales`. On iOS they are not.
- On iOS with `iosCustomBrowser`, see [Cancelling a flow](#cancelling-a-flow) for what `cancel()` can do.

`dangerouslyAllowInsecureHttpRequests` works the same on both platforms: it covers discovery, the code exchange, and the `authorizationEndpoint` and `endSessionEndpoint` pages the browser opens. Without it, an `http://` page rejects with `configuration_error` before the browser opens ([network options](./config#network-options)).

### Android browser

On Android the library opens the browser from its own activity. By default it uses an Auth Tab where the browser supports one, and a Custom Tab otherwise; see the [Android browser options](./config#android-browser-options). If the browser step ends without a result, the call rejects: with `user_cancelled` when the browser had opened, otherwise with `authentication_failed`.

:::warning[Start sign-in while the app is on screen]

Start `authorize` and `logout` while the app is on screen. Android 10 and later do not let an app in the background open the browser, and do not tell the app, so a call made then (from a timer or a push handler, say) opens nothing and waits until you call `cancel()`.

:::

With a full browser app (`chrome`, `firefox` or `samsung` in `androidAllowCustomBrowsers`), the user can switch back to your app before finishing. The library counts that as closing the browser: the call rejects with `user_cancelled`, and a redirect that arrives later is ignored, not kept for `resumePendingAuthorize()`. A Custom Tab or an Auth Tab keeps the flow when the user switches back through Recents, so prefer the `…CustomTab` names.

One case closes any browser step: the user leaves the browser and returns through the app's launcher icon. A `singleTask` main activity (the Expo and React Native template default) then clears the activities above it, and the call rejects with `user_cancelled`. This is Android task behaviour. Treat it as a cancel and let the user start again.

### Resuming an interrupted sign-in (Android)

On Android, the system can kill your app's process while the user is in the browser, for example under memory pressure. The library keeps the browser's result, and `resumePendingAuthorize` claims it and completes the token exchange. The same applies when the JavaScript reloads while the browser is open.

It resolves `null` when there is nothing to resume, so it is safe to call on every app start. On iOS, which has no process-death recovery, it always resolves `null`. Your `MainActivity` needs no changes.

```js
import { resumePendingAuthorize } from 'react-native-app-auth';

// At startup, before any authorize() call.
const result = await resumePendingAuthorize(config);
if (result) {
  // an interrupted authorize() was completed
}
```

:::warning[Resume before you sign in again]

Call it before you start any new `authorize()`. A new authorize or logout discards a waiting result, and Android logs a warning when it does.

:::

Pass the same configuration as the interrupted `authorize`. The library does not save the client secret or the exchange options with the browser result, so your app supplies them again. If your app signs in with more than one provider, restore the provider it used for that sign-in before you call `resumePendingAuthorize`, because these options supply that provider's credentials. `additionalParameters`, `clientSecret`, `clientAuthMethod`, `skipCodeExchange`, `dangerouslyAllowInsecureHttpRequests`, `customHeaders`, `additionalHeaders` and `connectionTimeoutSeconds` mean the same as in `authorize`. On iOS, `resumePendingAuthorize` checks the configuration, then resolves `null`; an invalid configuration rejects with `configuration_error` on every platform. With `skipCodeExchange: true`, recovery returns the authorization code, the original PKCE verifier and nonce without exchanging the code.

A waiting result is claimed once: later calls resolve `null`, even after a failed exchange. If recovery fails, start a new sign-in. A running `authorize()` receives its own result; `resumePendingAuthorize` does not touch it.
