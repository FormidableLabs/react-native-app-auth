# Strava

Strava does not follow the OAuth spec in two places, but it works with this library with the workarounds below.

If you don't already have an app, create one [here](https://www.strava.com/settings/apps).

Then set the redirect in your [API settings](https://www.strava.com/settings/api). Strava asks for an "Authorization Callback Domain" instead of a full redirect URL. Enter the part after `://`, for example `oauthredirect`; the config's redirect URL is then `myapp://oauthredirect`.

Find the client ID and secret on the app page and use them in your config:

:::warning[Client secret in the app]

This example puts a `clientSecret` in the app, where anyone can extract it. Read [client secrets](../client-secrets) for safer options.

:::

```js
const config = {
  clientId: '<client_id>',
  clientSecret: '<client_secret>',
  redirectUrl: 'myapp://oauthredirect',
  serviceConfiguration: {
    authorizationEndpoint: 'https://www.strava.com/oauth/mobile/authorize',
    tokenEndpoint:
      'https://www.strava.com/oauth/token?client_id=<client_id>&client_secret=<client_secret>',
  },
  scopes: ['activity:read_all'],
};

const authState = await authorize(config);
```

Strava wants the client ID and secret as query parameters of the token endpoint. The spec does not do this, so the config adds them to `tokenEndpoint` by hand.

## Revocation

The library's `revoke` does not work for Strava, because Strava expects an `access_token` parameter instead of `token`. Call Strava's endpoint with `fetch` instead:

```js
const res = await fetch(`https://www.strava.com/oauth/deauthorize?access_token=${accessToken}`, {
  method: 'POST',
});
```
