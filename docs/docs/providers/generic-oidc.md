---
sidebar_position: 0
---

# Any OpenID Connect provider

Your provider is not listed? If it supports [OpenID Connect discovery](https://openid.net/specs/openid-connect-discovery-1_0.html), start here.

1. Register a **native** or **public** client at your provider, with no client secret. See [client secrets](/docs/client-secrets).
2. Add a redirect URL with a scheme only your app uses, for example `com.mycompany.myapp:/oauthredirect`. Register that scheme in your app (see [Expo setup](/docs/usage/expo-setup) or [Manual setup](/docs/usage/manual-setup)).
3. Find the issuer. It is the URL before `/.well-known/openid-configuration`: if `https://auth.example.com/.well-known/openid-configuration` opens a JSON document, the issuer is `https://auth.example.com`.

```ts
import { authorize, refresh } from 'react-native-app-auth';
import type { AuthConfiguration } from 'react-native-app-auth';

const config: AuthConfiguration = {
  issuer: 'https://auth.example.com',
  clientId: '<YOUR_CLIENT_ID>',
  redirectUrl: 'com.mycompany.myapp:/oauthredirect',
  scopes: ['openid', 'profile', 'offline_access'],
};

const authState = await authorize(config);

if (authState.refreshToken) {
  await refresh(config, { refreshToken: authState.refreshToken });
}
```

- `offline_access` asks for a refresh token. Some providers use another scope, or a setting on the client.
- No discovery document? Pass the endpoints in `serviceConfiguration` instead of `issuer` (see [Configuration](/docs/usage/config#provider-endpoints)).
- If sign-in fails, check the [errors](/docs/usage/errors) page and the provider pages for similar setups.
