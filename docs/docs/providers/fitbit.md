# Fitbit

Fitbit provides an OAuth 2.0 endpoint for logging in with a Fitbit user's credentials. You'll need to first [register your Fitbit application here](https://dev.fitbit.com/apps/new).

Notes:

- Fitbit does not provide an OIDC discovery endpoint, so `serviceConfiguration` is used instead.
- Fitbit OAuth requires a [client secret](../client-secrets).

:::warning[Client secret in the app]

This example puts a `clientSecret` in the app, where anyone can extract it. Read [client secrets](../client-secrets) for safer options.

:::

```js
const config = {
  clientId: 'your-client-id-generated-by-fitbit',
  clientSecret: 'your-client-secret-generated-by-fitbit',
  redirectUrl: 'com.whatever.url.you.configured.in.fitbit.oauth://redirect', //note: path is required
  scopes: ['activity', 'sleep'],
  serviceConfiguration: {
    authorizationEndpoint: 'https://www.fitbit.com/oauth2/authorize',
    tokenEndpoint: 'https://api.fitbit.com/oauth2/token',
    revocationEndpoint: 'https://api.fitbit.com/oauth2/revoke',
  },
};

// Log in to get an authentication token
const authState = await authorize(config);

// Refresh token, when the provider issued one
if (authState.refreshToken) {
  const refreshedState = await refresh(config, {
    refreshToken: authState.refreshToken,
  });

  // Revoke token, the new one or the one you sent
  await revoke(config, {
    tokenToRevoke: refreshedState.refreshToken ?? authState.refreshToken,
    includeBasicAuth: true,
  });
}
```
