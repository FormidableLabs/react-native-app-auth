# AWS Cognito

First, set up a user pool in [the AWS console](https://eu-west-1.console.aws.amazon.com/cognito). In the details of the new user pool, go to `App clients` and create a client **without** a client secret (an app cannot keep one; see [client secrets](/docs/client-secrets)). Its alphanumeric ID is your `<CLIENT_ID>`.

Next, set up a domain name: in the pool's left menu, under **App Integration** > **Domain Name**. You choose the prefix. For example, the prefix `app-auth-test` in the region `eu-west-1` gives `https://app-auth-test.auth.eu-west-1.amazoncognito.com`. This is your `<YOUR_DOMAIN_NAME>`.

Finally, configure the app client under **App Integration** > **App Client Settings**:

1. Enable the user pool under Enabled Identity Providers.
2. Add the callback URL. It must match the `redirectUrl` in your config, for example `com.myclientapp://myclient/redirect`.
3. Enable the Authorization code grant.
4. Enable the `openid` scope.

```js
const config = {
  clientId: '<YOUR_CLIENT_ID>',
  redirectUrl: 'com.myclientapp://myclient/redirect',
  scopes: ['openid'],
  serviceConfiguration: {
    authorizationEndpoint: '<YOUR_DOMAIN_NAME>/oauth2/authorize',
    tokenEndpoint: '<YOUR_DOMAIN_NAME>/oauth2/token',
    revocationEndpoint: '<YOUR_DOMAIN_NAME>/oauth2/revoke',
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
