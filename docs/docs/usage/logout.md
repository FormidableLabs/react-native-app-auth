---
sidebar_position: 8
---

# Logout

This method will logout a user, as per the [OpenID Connect RP Initiated Logout](https://openid.net/specs/openid-connect-rpinitiated-1_0.html) specification. It requires an `idToken`, obtained after successfully authenticating with OpenID Connect, and a URL to redirect back after the logout has been performed.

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

- **issuer** or **serviceConfiguration** with an `endSessionEndpoint` - as in the [authorization config](./config)
- **additionalParameters** - (`object`) additional parameters for the end-session request
- **dangerouslyAllowInsecureHttpRequests** - (`boolean`) _ANDROID_ as in the authorization config
- **iosCustomBrowser**, **iosPrefersEphemeralSession** - _IOS_ as in the authorization config
- **androidAllowCustomBrowsers**, **androidPrefersEphemeralSession**, **androidUseAuthTab** - _ANDROID_ as in the [Android browser options](./config#android-browser-options). Logout has no Trusted Web Activity option.

`clientId` is not needed.

Pass the same `iosPrefersEphemeralSession` and `androidPrefersEphemeralSession` values as you passed to `authorize`. A private (ephemeral) browser session does not share cookies with a normal one, so a logout in one cannot end the provider session of the other.

#### `result`

- **idTokenHint** - (`string`) the ID token sent with the request
- **postLogoutRedirectUri** - (`string`) the redirect URI sent with the request
- **state** - (`string`) the state of the request. A response with a different `state` rejects with `end_session_failed`.

Logout shares the one-flow slot with `authorize`: while either is in flight, another rejects with `authentication_in_progress`, and [`cancel()`](./authorization#cancelling-a-flow) cancels a logout too. On Android, a logout that finishes after a JS reload or an app restart is dropped, with a warning in the log.
