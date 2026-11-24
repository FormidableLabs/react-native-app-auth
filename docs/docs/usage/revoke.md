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

`revoke` sends nothing to a plain `http://` issuer or revocation endpoint, configured or discovered, unless `dangerouslyAllowInsecureHttpRequests` is `true`. This is the rule of the native calls, on both platforms. Without the flag it rejects with `configuration_error` before sending anything; schemes other than `http` and `https` are always refused.

:::

:::note[`revoke` follows redirects]

The native calls follow no HTTP redirects. `revoke` uses React Native's `fetch`, which follows them on both platforms and has no option to refuse them. So only the first URL is checked against the rule above. Configure the final revocation URL, not one that redirects.

:::

#### `revokeConfig`

- **tokenToRevoke** - (`string`) Required. The access token or refresh token to revoke.
- **sendClientId** - (`boolean`) (default: `false`) also sends `client_id` in the request body. Some providers require it.
- **includeBasicAuth** - (`boolean`) (default: `false`) sends the client credentials in an HTTP Basic `Authorization` header. It needs a `clientSecret` in the config; without one, `revoke` rejects before sending anything.

The Basic header is built as for the token endpoint ([RFC 6749 section 2.3.1](https://tools.ietf.org/html/rfc6749#section-2.3.1)): the client ID and secret are each form-urlencoded, joined with `:`, and base64-encoded from UTF-8.

#### Result

`revoke` runs in JavaScript with `fetch`, not in the native module. It resolves with no value when the revocation endpoint answers with a 2xx status. RFC 7009 has the server answer 200 also for a token that is already invalid. Otherwise it rejects:

- `revoke_failed` - the endpoint answered with another status (the message names it, for example `Token revocation failed with HTTP status 400`), the request could not be sent (the original error is the `cause`), or it timed out.
- `service_configuration_fetch_error` - the discovery document could not be fetched, had a status other than 2xx, was not valid JSON, had no `revocation_endpoint`, or timed out. Nothing is sent to a revocation endpoint.
- `configuration_error` - the input is invalid, before any request.

Without a `revocationEndpoint` in `serviceConfiguration`, every call fetches the issuer's discovery document first, at `<issuer>/.well-known/openid-configuration`. A trailing slash on the issuer is not doubled, as in the native calls.

`connectionTimeoutSeconds` bounds each request (discovery and revocation). The default is 15 seconds on both platforms, the Android default of the native calls. `customHeaders` and `additionalHeaders` do not apply to `revoke`.
