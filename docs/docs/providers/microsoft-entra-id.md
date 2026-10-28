# Microsoft Entra ID

To sign in with the Microsoft identity platform, [register an Entra application](https://learn.microsoft.com/en-us/entra/identity-platform/quickstart-register-app). Microsoft offers several platform configurations; this example uses **Mobile and desktop applications**.

Please note:

- Microsoft Entra ID has no revocation endpoint, so `revoke` does not work.
- The application (client) ID is on your Entra application's overview page.
- Authorization and Token endpoints can be found under the `Endpoints` link at the top of the page in your Entra application's dashboard.
- Use explicit endpoints, as below, for the multi-tenant `common` and `organizations` authorities. Their discovery documents publish a template issuer (`https://login.microsoftonline.com/{tenantid}/v2.0`) that never equals a real tenant's issuer. With explicit endpoints, the authorization response's `iss` parameter is not checked.

```js
const config = {
  serviceConfiguration: {
    authorizationEndpoint: 'https://login.microsoftonline.com/{TENANT_ID}/oauth2/v2.0/authorize',
    tokenEndpoint: 'https://login.microsoftonline.com/{TENANT_ID}/oauth2/v2.0/token',
  },
  clientId: '<APPLICATION_ID>',
  redirectUrl: 'com.my-app://oauth/redirect', // 'com.my-app' should correspond to your app name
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
