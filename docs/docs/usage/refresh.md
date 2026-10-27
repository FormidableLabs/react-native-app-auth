---
sidebar_position: 5
---

# Refresh Token

This method will refresh the accessToken using the refreshToken. Some auth providers will also give
you a new refreshToken.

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

- **accessToken** - (`string`) the new access token
- **accessTokenExpirationDate** - (`string`, optional) absent when the response has no `expires_in`
- **additionalParameters** - (`{ [name: string]: string }`) additional parameters from the token response
- **idToken** - (`string`, optional) absent when the provider returned no new ID token
- **refreshToken** - (`string`, optional) absent when the provider did not issue a new refresh token. Keep the one you sent.
- **tokenType** - (`string`) the token type

With a `clientSecret`, `clientAuthMethod` decides how it is sent: in the Authorization header for `basic` (the default), or in the request body for `post`. It is never sent both ways.
