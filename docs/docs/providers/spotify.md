# Spotify

If you don't have a Spotify app yet, create one in the [dashboard](https://developer.spotify.com/dashboard/applications).

Open your app, go to settings and add a redirect URL, for example `com.myapp:/oauth`.

Note: on iOS, the Spotify redirect only works with a single `/` after the scheme.

:::warning[Client secret in the app]

This example puts a `clientSecret` in the app, where anyone can extract it. Read [client secrets](../client-secrets) for safer options.

:::

```js
const config = {
  clientId: '<client_id>', // available on the app page
  clientSecret: '<client_secret>', // click "show client secret" to see this
  redirectUrl: 'com.myapp:/oauth', // the redirect you defined after creating the app
  scopes: ['user-read-email', 'playlist-modify-public', 'user-read-private'], // the scopes you need to access
  serviceConfiguration: {
    authorizationEndpoint: 'https://accounts.spotify.com/authorize',
    tokenEndpoint: 'https://accounts.spotify.com/api/token',
  },
};

const authState = await authorize(config);
```

## Managing Client Secrets

In order to avoid storing the `clientSecret` in the client, Spotify has published a token exchange package that can be used to move this step to the backend:
https://github.com/bih/spotify-token-swap-service

Point `tokenEndpoint` at wherever you host that service, and remove the secret from your app:

```js
const config = {
  clientId: '<client_id>', // available on the app page
  redirectUrl: 'com.myapp:/oauth', // the redirect you defined after creating the app
  scopes: ['user-read-email', 'playlist-modify-public', 'user-read-private'], // the scopes you need to access
  serviceConfiguration: {
    authorizationEndpoint: 'https://accounts.spotify.com/authorize',
    tokenEndpoint: 'https://my-token-service/api/token',
  },
};

const authState = await authorize(config);
```
