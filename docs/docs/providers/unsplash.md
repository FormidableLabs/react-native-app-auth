# Unsplash

If you don't have an Unsplash app yet, [create one](https://unsplash.com/oauth/applications).

Once you have an app, go to your app page. Here you'll need to add two things:

1. Redirect URL
   Under "Redirect URLs", add one for your app, for example `com.myapp://oauth`, and save

2. Scopes
   Under "Scopes", add the scopes you want to request from the user, e.g, "public"

:::warning[Client secret in the app]

This example puts a `clientSecret` in the app, where anyone can extract it. Read [client secrets](../client-secrets) for safer options.

:::

```js
const config = {
  usePKCE: false, // Unsplash does not support PKCE
  clientId: '<client_id>', // found under App Credentials
  clientSecret: '<client_secret>', // found under App Credentials
  scopes: ['public'], // choose any of the scopes set up in step 2
  redirectUrl: 'com.myapp://oauth', // set up in step 1
  serviceConfiguration: {
    authorizationEndpoint: 'https://unsplash.com/oauth/authorize',
    tokenEndpoint: 'https://unsplash.com/oauth/token',
  },
};

const authState = await authorize(config);
```
