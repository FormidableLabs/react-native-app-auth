# Microsoft

1. Use `serviceConfiguration`, not `issuer`. The `common` discovery document (`https://login.microsoftonline.com/common/v2.0/.well-known/openid-configuration`) publishes the template issuer `https://login.microsoftonline.com/{tenantid}/v2.0`, which never matches a real tenant.

2. The redirect URL differs per platform:

   - iOS: msauth.com.example.app://auth/
   - Android: com.example.app://msauth/`<SIGNATURE_HASH>`/

3. Microsoft has no revocation endpoint, so `revoke` does not work.

```js
const config = {
  serviceConfiguration: {
    authorizationEndpoint: 'https://login.microsoftonline.com/common/oauth2/v2.0/authorize',
    tokenEndpoint: 'https://login.microsoftonline.com/common/oauth2/v2.0/token',
  },
  clientId: '<APPLICATION_ID>',
  redirectUrl: '<REDIRECT_URL>',
  scopes: ['openid', 'profile', 'email', 'offline_access'],
};

// Log in to get an authentication token
const authState = await authorize(config);

// Refresh token, when the provider issued one
if (authState.refreshToken) {
  const refreshedState = await refresh(config, {
    refreshToken: authState.refreshToken,
  });
}
```
