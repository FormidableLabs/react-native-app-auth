# GitHub

Go to [OAuth Apps](https://github.com/settings/developers) to create your app.

For the Authorization callback URL, choose something like `com.myapp://oauthredirect`, and use the same scheme (`com.myapp`) for `appAuthRedirectScheme` in `android/app/build.gradle`.

Notes:

- GitHub has no OpenID Connect discovery, so the config uses `serviceConfiguration`.
- GitHub answers the token request with form data unless asked for JSON, hence the `Accept` header.
- The library's `revoke` does not work for GitHub: GitHub revokes tokens with its own REST API ([`DELETE /applications/{client_id}/token`](https://docs.github.com/en/rest/apps/oauth-applications#delete-an-app-token)), authenticated with the client ID and secret. Call it from your backend.

:::warning[Client secret in the app]

This example puts a `clientSecret` in the app, where anyone can extract it. Read [client secrets](../client-secrets) for safer options.

:::

```js
const config = {
  redirectUrl: 'com.myapp://oauthredirect',
  clientId: '<client-id>',
  clientSecret: '<client-secret>',
  scopes: ['read:user'], // https://docs.github.com/en/apps/oauth-apps/building-oauth-apps/scopes-for-oauth-apps
  additionalHeaders: { Accept: 'application/json' },
  serviceConfiguration: {
    authorizationEndpoint: 'https://github.com/login/oauth/authorize',
    tokenEndpoint: 'https://github.com/login/oauth/access_token',
  },
};

// Log in to get an authentication token
const authState = await authorize(config);
```
