# Okta

Full support out of the box.

You need an Okta application to sign in against. If you don't have an Okta Developer account, [sign up for free](https://developer.okta.com/signup/).

1. In your Okta Developer account, go to **Applications** > **Applications** > **Create App Integration**.
2. Choose **OIDC - OpenID Connect**, then **Native Application**, then **Next**.
3. Give the app integration a name, for example `React Native`. Select `Refresh Token` as a grant type, in addition to the default `Authorization Code`.
4. Copy the **Sign-in redirect URI**, for example `com.oktapreview.dev-158606:/callback`. This is your `redirectUrl`.
5. Click **Save**. Copy the client ID from the next screen into your config.

For `logout`, `postLogoutRedirectUrl` must be one of the **Sign-out redirect URIs** in **General Settings** > **LOGIN** on the application page.

```js
const config = {
  issuer: 'https://{yourOktaDomain}.com/oauth2/default',
  clientId: '{clientId}',
  redirectUrl: 'com.{yourReversedOktaDomain}:/callback',
  scopes: ['openid', 'profile'],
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

// End session, when the provider returned an ID token
if (authState.idToken) {
  await logout(config, {
    idToken: authState.idToken,
    postLogoutRedirectUrl: 'com.{yourReversedOktaDomain}:/logout',
  });
}
```
