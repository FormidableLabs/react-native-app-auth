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
- **accessTokenExpirationDate** - (`string`, optional) absent when the response has no `expires_in`. A string `expires_in` gives no date on iOS (the value goes to `additionalParameters`); Android reads it.
- **additionalParameters** - (`{ [name: string]: string }`) additional parameters from the token response. Always present; empty when there were none.
- **idToken** - (`string`, optional) absent when the provider returned no new ID token
- **refreshToken** - (`string`, optional) absent when the provider did not issue a new refresh token. Keep the one you sent.
- **tokenType** - (`string`) the token type. A response without `token_type` rejects with `token_refresh_failed`. If the provider rotates refresh tokens, the new one is lost with it.

The refresh request also sends the config's `scopes` and `additionalParameters`, on both platforms.

With a `clientSecret`, `clientAuthMethod` decides how it is sent: in the Authorization header for `basic` (the default), or in the request body for `post`. It is never sent both ways.
