---
sidebar_position: 3
---

# Refresh

`refresh` exchanges a refresh token for a new access token. Some providers also issue a new refresh token.

```js
import { refresh } from 'react-native-app-auth';

const config = {
  issuer: '<YOUR_ISSUER_URL>',
  clientId: '<YOUR_CLIENT_ID>',
  redirectUrl: '<YOUR_REDIRECT_URL>',
  scopes: ['<YOUR_SCOPES_ARRAY>'],
};

const result = await refresh(config, {
  refreshToken: `<REFRESH_TOKEN>`,
});

// Keep the refresh token you sent when the provider did not issue a new one.
const nextRefreshToken = result.refreshToken ?? '<REFRESH_TOKEN>';
```

#### `result`

- **accessToken** - (`string`) the new access token. A response without `access_token` rejects with `token_refresh_failed`.
- **accessTokenExpirationDate** - (`string`, optional) absent when the response has no `expires_in`. A string that holds only a decimal number, such as `"3600"`, counts as a number on both platforms. Any other value gives no date, except a JSON boolean on iOS, which AppAuth-iOS reads as 0 or 1 second.
- **additionalParameters** - (`{ [name: string]: string }`) additional parameters from the token response. Always present; empty when there were none.
- **idToken** - (`string`, optional) absent when the provider returned no new ID token
- **refreshToken** - (`string`, optional) absent when the provider did not issue a new refresh token. Keep the one you sent.
- **tokenType** - (`string`) the token type. `Bearer` when the response has no `token_type`, or a null or empty one (RFC 6750). A `token_type` that is neither a string nor null rejects with `token_refresh_failed`.

The refresh request also sends the config's `scopes` and `additionalParameters`, on both platforms.

With a `clientSecret`, `clientAuthMethod` decides how it is sent: in the Authorization header for `basic` (the default), or in the request body for `post`. It is never sent both ways.
