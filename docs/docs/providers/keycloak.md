# Keycloak

Keycloak releases from before [May 2020](https://github.com/keycloak/keycloak/pull/7106) publish no revocation endpoint, so `revoke` needs a newer Keycloak.

The issuer is your realm's URL. Keycloak 17 and later serve it at `https://<host>/realms/<realm>`; older releases add `/auth` before `/realms`. This example uses [JHipster](https://www.jhipster.tech/)'s default Keycloak Docker image:

```js
const config = {
  issuer: 'http://localhost:9080/realms/jhipster',
  clientId: 'web_app',
  redirectUrl: '<YOUR_REDIRECT_SCHEME>:/callback',
  scopes: ['openid', 'profile'],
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

:::warning[Local `http://` issuer]

The example issuer is a local server on plain `http://`. That needs `dangerouslyAllowInsecureHttpRequests: true` on both platforms, and on iOS also an App Transport Security exception. Use `https://` outside local testing.

:::
