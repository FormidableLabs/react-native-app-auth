# Coinbase

Create a new OAuth application in the [console](https://www.coinbase.com/oauth/applications/new).

Note the client ID and the client secret. The secret is shown only once; if you lose it, you have to create the application again.

:::warning[Client secret in the app]

This example puts a `clientSecret` in the app, where anyone can extract it. Read [client secrets](../client-secrets) for safer options.

:::

```js
const config = {
  clientId: '<your-client-id>',
  clientSecret: '<your-client-secret>',
  redirectUrl: 'myapp://redirect', // this can be any valid uri as long as it's the same as what you configured
  scopes: ['wallet:accounts:read'], // https://developers.coinbase.com/docs/wallet/permissions
  serviceConfiguration: {
    authorizationEndpoint: 'https://www.coinbase.com/oauth/authorize',
    tokenEndpoint: 'https://api.coinbase.com/oauth/token',
    revocationEndpoint: 'https://api.coinbase.com/oauth/revoke',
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
  });
}
```
