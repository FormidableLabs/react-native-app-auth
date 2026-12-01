# FusionAuth

:::note

FusionAuth does not publish a revocation endpoint, so `revoke` does not work. Everything else does.

:::

- [Install FusionAuth](https://fusionauth.io/docs/v1/tech/installation-guide).
- Create an application in the admin screen. Note the client id.
- Set the application's redirect URL to a value like `fusionauth.demo:/callback`, where `fusionauth.demo` is a scheme your app registers.

Use this configuration, with your application ID as `clientId` and your scheme in place of `fusionauth.demo`:

```js
const config = {
  issuer: 'http://localhost:9011',
  clientId: '253eb7aa-687a-4bf3-b12b-26baa40eecbf',
  redirectUrl: 'fusionauth.demo:/callback',
  scopes: ['offline_access', 'openid'],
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

FusionAuth has a [full tutorial](https://fusionauth.io/blog/2020/08/19/securing-react-native-with-oauth).
