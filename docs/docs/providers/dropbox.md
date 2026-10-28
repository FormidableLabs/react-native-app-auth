# Dropbox

Dropbox provides an OAuth 2.0 endpoint for logging in with a Dropbox user's credentials. You'll need to first [register your Dropbox application here](https://www.dropbox.com/developers/apps/create).

Please note:

- Dropbox has no OpenID Connect discovery endpoint, so the config uses `serviceConfiguration`.
- Dropbox requires a [client secret](/docs/client-secrets).
- Dropbox access tokens expire after a few hours. `token_access_type: 'offline'` asks Dropbox for a refresh token, which you pass to [`refresh`](/docs/usage/refresh) to get a new access token.

```js
const config = {
  clientId: 'your-client-id-generated-by-dropbox',
  clientSecret: 'your-client-secret-generated-by-dropbox',
  redirectUrl: 'your.app.bundle.id://oauth',
  scopes: [],
  serviceConfiguration: {
    authorizationEndpoint: 'https://www.dropbox.com/oauth2/authorize',
    tokenEndpoint: `https://www.dropbox.com/oauth2/token`,
  },
  additionalParameters: {
    token_access_type: 'offline',
  },
};

// Log in to get an authentication token
const authState = await authorize(config);
const dropboxUID = authState.tokenAdditionalParameters?.account_id;

// Refresh token, when the provider issued one
if (authState.refreshToken) {
  const refreshedState = await refresh(config, {
    refreshToken: authState.refreshToken,
  });
}
```
