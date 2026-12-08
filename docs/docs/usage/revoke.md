---
sidebar_position: 5
---

# Revoke

`revoke` revokes an access token or a refresh token at the provider's [revocation endpoint](https://www.rfc-editor.org/rfc/rfc7009).

```js
import { revoke } from 'react-native-app-auth';

const config = {
  issuer: '<YOUR_ISSUER_URL>',
  clientId: '<YOUR_CLIENT_ID>',
  clientSecret: '<YOUR_CLIENT_SECRET>', // only for includeBasicAuth
};

try {
  await revoke(config, {
    tokenToRevoke: `<TOKEN_TO_REVOKE>`,
    includeBasicAuth: true,
    sendClientId: true,
  });
} catch (error) {
  // error.code is 'revoke_failed', 'service_configuration_fetch_error' or 'configuration_error'
}
```

`revoke` reads `issuer` or `serviceConfiguration`, `clientId`, `clientSecret`, `dangerouslyAllowInsecureHttpRequests` and `connectionTimeoutSeconds` from the config, so you can pass the config you use for `authorize`. In TypeScript, the config type is `RevokeAuthConfiguration`; every `AuthConfiguration` is one.

:::warning[Plain `http://` is refused]

`revoke` sends nothing to a plain `http://` issuer or revocation endpoint, configured or discovered, unless `dangerouslyAllowInsecureHttpRequests` is `true`. This is the rule of the other calls, on both platforms. Without the flag, a configured `http://` issuer or endpoint rejects with `configuration_error`, and an `http://` endpoint from the discovery document rejects with `revoke_failed`; the token is not sent. Schemes other than `http` and `https` are always refused.

:::

:::warning[`revoke` does not follow redirects]

Like the other calls, `revoke` follows no HTTP redirect, so the token and the Basic credentials never go to another address. A 3xx answer rejects with `revoke_failed`. If your provider redirects the revocation URL (for example to add a trailing slash), put the final URL in `serviceConfiguration.revocationEndpoint`.

:::

#### `revokeConfig`

- **tokenToRevoke** - (`string`) Required. The access token or refresh token to revoke.
- **sendClientId** - (`boolean`) (default: `false`) also sends `client_id` in the request body. Some providers require it.
- **includeBasicAuth** - (`boolean`) (default: `false`) sends the client credentials in an HTTP Basic `Authorization` header. It needs a `clientSecret` in the config; without one, `revoke` rejects before sending anything.

The Basic header is built as for the token endpoint ([RFC 6749 section 2.3.1](https://tools.ietf.org/html/rfc6749#section-2.3.1)): the client ID and secret are each form-urlencoded, joined with `:`, and base64-encoded from UTF-8.

#### Result

`revoke` checks its input in JavaScript, then sends the request from the native module, like the other calls. It needs the native module: where it is not linked (Jest without a mock, web, Expo Go), `revoke` rejects with `configuration_error`. It resolves with no value when the revocation endpoint answers with a 2xx status. RFC 7009 has the server answer 200 also for a token that is already invalid. Otherwise it rejects:

- `revoke_failed` - the endpoint answered with another status, 3xx included (the message names it, for example `Token revocation failed with HTTP status 400`), the request could not be sent or timed out (the platform's message is in `nativeError`), or a discovered endpoint is plain `http://` without `dangerouslyAllowInsecureHttpRequests`.
- `service_configuration_fetch_error` - the discovery document could not be fetched or read, or it has no `revocation_endpoint`. Nothing is sent to a revocation endpoint.
- `configuration_error` - the input is invalid, before any request.

Without a `revocationEndpoint` in `serviceConfiguration`, `revoke` reads the endpoint from the issuer's discovery document, at `<issuer>/.well-known/openid-configuration`, as the other calls discover. With `serviceConfiguration` but no `revocationEndpoint` and no `issuer`, `revoke` has no endpoint and rejects with `configuration_error`. An empty `revocationEndpoint` counts as none. On Android it uses a document that `prefetchConfiguration` or an earlier call already fetched for the same issuer.

`connectionTimeoutSeconds` bounds each request (discovery and revocation). The default is 15 seconds on both platforms, the Android default of the other calls. `customHeaders` and `additionalHeaders` do not apply to `revoke`.
