# Azure Active Directory

Azure Active Directory has two OAuth endpoints, [v1 and v2](https://docs.microsoft.com/en-us/azure/active-directory/develop/azure-ad-endpoint-comparison). This page covers v1, which you need only when v2's [limitations](https://docs.microsoft.com/en-us/azure/active-directory/develop/azure-ad-endpoint-comparison#limitations) rule it out, for example if your application relies on SAML. For v2, see [Microsoft Entra ID](./microsoft-entra-id).

## V1

The main difference between v1 and v2 is that v1 uses _resources_ and v2 uses _scopes_ for access management.

V1 [does not specify a revocation endpoint](https://docs.microsoft.com/en-us/azure/active-directory/active-directory-configurable-token-lifetimes#access-tokens) because the access token are not revokable. Therefore `revoke` functionality doesn't work.

See the [Azure docs on requesting an access token](https://docs.microsoft.com/en-us/azure/active-directory/develop/active-directory-protocols-oauth-code#request-an-authorization-code) for more info on additional parameters.

Notes:

- V1 ignores `scopes`, but the config type requires the field, so pass an empty array.
- `additionalParameters.resource` may be required based on the tenant settings.

```js
const config = {
  issuer: 'https://login.microsoftonline.com/your-tenant-id',
  clientId: 'your-client-id',
  redirectUrl: 'com.myapp://oauth/redirect/',
  scopes: [], // ignored by v1
  additionalParameters: {
    resource: 'your-resource',
  },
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

## V2

For the v2 endpoint, see [Microsoft Entra ID](./microsoft-entra-id).
