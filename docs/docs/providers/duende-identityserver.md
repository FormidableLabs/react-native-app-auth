---
slug: /providers/identity-server-4
---

# Duende IdentityServer

[Duende IdentityServer](https://duendesoftware.com/products/identityserver) and its predecessor, IdentityServer4, work out of the box. Two things to know:

1. To get a refresh token, request the `offline_access` scope.
2. To revoke a token, send the client ID in the request body (`sendClientId: true`). The OAuth spec does not require this.

The example uses Duende's public demo server and its `interactive.public` client, as the example apps in this repository do.

```js
// Note "offline_access" scope is required to get a refresh token
const config = {
  issuer: 'https://demo.duendesoftware.com',
  clientId: 'interactive.public',
  redirectUrl: 'io.identityserver.demo:/oauthredirect',
  scopes: ['openid', 'profile', 'offline_access'],
};

// Log in to get an authentication token
const authState = await authorize(config);

// Refresh token, when the provider issued one
if (authState.refreshToken) {
  const refreshedState = await refresh(config, {
    refreshToken: authState.refreshToken,
  });

  // Revoke token, the new one or the one you sent. IdentityServer expects a client ID on revoke
  await revoke(config, {
    tokenToRevoke: refreshedState.refreshToken ?? authState.refreshToken,
    sendClientId: true,
  });
}
```

<details>
  <summary>Example client configuration on your own server</summary>

```csharp
var client = new Client
{
  ClientId = "native.code",
  ClientName = "Native Client (Code with PKCE)",
  RequireClientSecret = false,
  RedirectUris = { "io.identityserver.demo:/oauthredirect" },
  AllowedGrantTypes = GrantTypes.Code,
  RequirePkce = true,
  AllowedScopes = { "openid", "profile" },
  AllowOfflineAccess = true
};
```

</details>
