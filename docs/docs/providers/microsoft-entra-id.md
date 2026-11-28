# Microsoft Entra ID

To sign in with the Microsoft identity platform, [register an Entra application](https://learn.microsoft.com/en-us/entra/identity-platform/quickstart-register-app) with the **Mobile and desktop applications** platform configuration. The application (client) ID is on the application's overview page, and the endpoints are under **Endpoints** at the top of its dashboard.

Notes:

- Microsoft Entra ID has no revocation endpoint, so `revoke` does not work. With an `issuer`, it rejects with `service_configuration_fetch_error`. With `serviceConfiguration` and no `issuer`, it rejects with `configuration_error`.
- The redirect URL Microsoft suggests differs per platform:
  - iOS: `msauth.<BUNDLE_ID>://auth/`. Keep the trailing slash; without it, sign-in fails on iOS.
  - Android: `<PACKAGE_NAME>://msauth/<SIGNATURE_HASH>/`
- For `logout`, see the requirements in [this issue comment](https://github.com/FormidableLabs/react-native-app-auth/issues/715#issuecomment-1057444218).

## Single tenant

An app for one tenant can use discovery:

```js
const config = {
  issuer: 'https://login.microsoftonline.com/<TENANT_ID>/v2.0',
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

## Multi-tenant (`common`, `organizations`)

Use `serviceConfiguration`, not `issuer`. The `common` and `organizations` discovery documents publish a template issuer (`https://login.microsoftonline.com/{tenantid}/v2.0`) that never equals a real tenant's issuer, so with `issuer` the sign-in rejects with `token_exchange_failed`. With explicit endpoints, the authorization response's `iss` parameter is not checked.

Include `endSessionEndpoint` if you call `logout`; without it, `logout` rejects with `configuration_error`.

```js
const config = {
  serviceConfiguration: {
    authorizationEndpoint: 'https://login.microsoftonline.com/common/oauth2/v2.0/authorize',
    tokenEndpoint: 'https://login.microsoftonline.com/common/oauth2/v2.0/token',
    endSessionEndpoint: 'https://login.microsoftonline.com/common/oauth2/v2.0/logout',
  },
  clientId: '<APPLICATION_ID>',
  redirectUrl: '<REDIRECT_URL>',
  scopes: ['openid', 'profile', 'email', 'offline_access'],
};

// Log in to get an authentication token
const authState = await authorize(config);
```
