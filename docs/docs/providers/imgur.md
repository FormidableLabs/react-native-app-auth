# Imgur

First [register your Imgur application](https://api.imgur.com/oauth2/addclient). [This issue comment](https://github.com/FormidableLabs/react-native-app-auth/issues/516#issuecomment-2115465572) walks through the setup.

Imgur has no OpenID Connect discovery endpoint, so the config uses `serviceConfiguration`.

:::caution[Encoded redirect URL]

This config comes from a community setup that encodes the redirect URL. On Android, an encoded redirect URL has no scheme, so no activity receives it and `authorize` rejects with `configuration_error` before the browser opens. If Imgur accepts the plain URL, pass it without `encodeURIComponent`.

:::

```js
const config = {
  clientId: 'abc79a5abcdb30e', // your client id
  redirectUrl: encodeURIComponent('com.myapp://oauth/callback'), // must wrap it in encodeURIComponent
  scopes: [],
  serviceConfiguration: {
    authorizationEndpoint: 'https://api.imgur.com/oauth2/authorize',
    tokenEndpoint: 'https://api.imgur.com/oauth2/token',
  },
};

// Log in to get an authentication token
const authState = await authorize(config);
```
