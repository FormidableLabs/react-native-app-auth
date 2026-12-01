---
sidebar_position: 1
slug: /client-secrets
---

# Client Secrets

:::danger[A secret in your app is not secret]

Avoid putting a static client secret in your app. Anyone can extract it from the app binary and then pretend to be your app. The AppAuth authors [give the same advice](https://github.com/openid/AppAuth-Android#utilizing-client-secrets-dangerous).

:::

Better options, in order:

1. Register your app as a **public client** (no secret) and rely on PKCE, which this library uses by default.
2. If your provider insists on a secret, do the code exchange on **your backend**, where the secret stays hidden. Use `skipCodeExchange: true` and send the returned `authorizationCode`, `codeVerifier` and `nonce` to your server. After the exchange, the server must check that the ID token's `nonce` claim equals the `nonce` it received, as OpenID Connect requires; otherwise a replayed ID token goes unnoticed. See [Authorization](./usage/authorization#result).
3. A secret from [dynamic client registration](./usage/register) is unique to one installation, so it is safe to keep in the app.

When a static secret cannot be avoided, pass it as `clientSecret` to `authorize` and `refresh`. `clientAuthMethod` decides how it is sent: in an HTTP Basic header (`'basic'`, the default) or in the request body (`'post'`). Use whichever your provider expects. See [Configuration](./usage/config#request-options).
