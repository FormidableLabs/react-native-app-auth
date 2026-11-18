# Slack

If you don't have a Slack app yet, [create one](https://api.slack.com/apps).

:::note

This page uses Slack's original OAuth endpoints. Slack now recommends [OAuth v2](https://api.slack.com/authentication/oauth-v2) (`https://slack.com/oauth/v2/authorize` and `https://slack.com/api/oauth.v2.access`), whose token response puts user tokens under `authed_user`, so `accessToken` may not hold the token you expect. Check which token your app needs before you switch.

:::

Once you have an app, go "Add features and functionality" => "Permissions". Here you'll need to add two things:

1. Redirect URL
   Under "Redirect URLs", add one for your app, for example `com.myapp://oauth`, and save

2. Scopes
   Under "Scopes", add the scopes you want to request from the user, e.g, "emoji:read"

:::warning[Client secret in the app]

This example puts a `clientSecret` in the app, where anyone can extract it. Read [client secrets](../client-secrets) for safer options.

:::

```js
const config = {
  clientId: '<client_id>', // found under App Credentials
  clientSecret: '<client_secret>', // found under App Credentials
  scopes: ['emoji:read'], // choose any of the scopes set up in step 2
  redirectUrl: 'com.myapp://oauth', // set up in step 1
  serviceConfiguration: {
    authorizationEndpoint: 'https://slack.com/oauth/authorize',
    tokenEndpoint: 'https://slack.com/api/oauth.access',
  },
};

const authState = await authorize(config);
```
