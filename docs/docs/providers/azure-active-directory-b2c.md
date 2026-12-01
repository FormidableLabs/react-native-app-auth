# Azure Active Directory B2C

Detailed documentation [here](https://docs.microsoft.com/en-us/azure/active-directory-b2c/openid-connect).

```js
const config = {
  issuer: 'https://<TENANT_NAME>.b2clogin.com/<TENANT_NAME>.onmicrosoft.com/<USER_FLOW_NAME>/v2.0',
  clientId: '<APPLICATION_ID>',
  redirectUrl: 'com.myapp://redirect/url/', // the redirectUrl must end with a slash
  scopes: ['openid', 'offline_access'],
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

## The `iss` check

B2C discovery publishes an issuer with the tenant ID, not the user-flow URL you pass as `issuer`. This is fine: the library compares the authorization response's `iss` with the issuer in the discovery document, not with the URL you pass. B2C does not send `iss` today, so the check does not apply. If a sign-in rejects with `authentication_error` because of `iss`, pass explicit `serviceConfiguration` endpoints instead.
