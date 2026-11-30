---
sidebar_position: 4
---

# Logout

`logout` ends the user's session at the provider, as described in [OpenID Connect RP-Initiated Logout](https://openid.net/specs/openid-connect-rpinitiated-1_0.html). It needs the `idToken` from a sign-in and a URL for the provider to send the user back to.

```js
import { logout } from 'react-native-app-auth';

const config = {
  issuer: '<YOUR_ISSUER_URL>',
};

const result = await logout(config, {
  idToken: '<ID_TOKEN>',
  postLogoutRedirectUrl: '<POST_LOGOUT_URL>',
});
```

#### `config`

- **issuer** or **serviceConfiguration** - as in the [configuration](./config#provider-endpoints). An explicit `serviceConfiguration` needs `authorizationEndpoint` and `tokenEndpoint` as well as `endSessionEndpoint`, on both platforms; without an end-session endpoint, configured or discovered, `logout` rejects with `configuration_error` before it opens the browser
- **additionalParameters** - (`{ [name: string]: string }`) extra parameters for the end-session request
- **iosCustomBrowser**, **iosPrefersEphemeralSession** - iOS only, as in the [configuration](./config#platform-differences)
- **dangerouslyAllowInsecureHttpRequests** - as in the [configuration](./config#network-options). It applies to discovery and to the `endSessionEndpoint` page the browser opens: without it, an `http://` end-session endpoint rejects with `configuration_error`
- **androidAllowCustomBrowsers**, **androidPrefersEphemeralSession**, **androidUseAuthTab** - Android only, as in the [Android browser options](./config#android-browser-options). Logout has no Trusted Web Activity option.

`clientId` is not needed. You can pass the config you use for `authorize`.

The `postLogoutRedirectUrl` comes back to your app like the sign-in redirect, so its scheme must be one your app registers, and your provider must allow it as a post-logout redirect.

:::warning[Use the same browser session as `authorize`]

Pass the same `iosPrefersEphemeralSession` and `androidPrefersEphemeralSession` values as you passed to `authorize`. A private (ephemeral) browser session does not share cookies with a normal one, so a logout in one cannot end the provider session of the other.

:::

#### `result`

- **idTokenHint** - (`string`) the ID token sent with the request
- **postLogoutRedirectUri** - (`string`) the redirect URL sent with the request
- **state** - (`string`) the state of the request. A response without this `state` rejects with `end_session_failed`. On the Android Custom Tabs path and with `iosCustomBrowser`, a response with another `state` is ignored and the logout keeps waiting.

Logout shares the one-flow slot with `authorize`: while either is in flight, another rejects with `authentication_in_progress`, and [`cancel()`](./authorization#cancelling-a-flow) cancels a logout too. On Android, a logout that finishes after a JS reload or an app restart is dropped, with a warning in the log.
