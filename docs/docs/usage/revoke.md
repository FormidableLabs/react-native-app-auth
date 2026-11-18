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

const response = await revoke(config, {
  tokenToRevoke: `<TOKEN_TO_REVOKE>`,
  includeBasicAuth: true,
  sendClientId: true,
});
if (!response.ok) {
  // the provider refused the request
}
```

`revoke` reads `issuer` or `serviceConfiguration`, `clientId`, `clientSecret` and `dangerouslyAllowInsecureHttpRequests` from the config, so you can pass the config you use for `authorize`.

:::warning[Plain `http://` is refused]

`revoke` sends nothing to a plain `http://` issuer or revocation endpoint, configured or discovered, unless `dangerouslyAllowInsecureHttpRequests` is `true`. This applies on iOS too, where the native calls leave `http://` to App Transport Security. Without the flag it rejects with `configuration_error` before sending anything; schemes other than `http` and `https` are always refused. Only the first URL is checked: `fetch` follows redirects, and React Native offers no way to stop it.

:::

#### `revokeConfig`

- **tokenToRevoke** - (`string`) Required. The access token or refresh token to revoke.
- **sendClientId** - (`boolean`) (default: `false`) also sends `client_id` in the request body. Some providers require it.
- **includeBasicAuth** - (`boolean`) (default: `false`) sends the client credentials in an HTTP Basic `Authorization` header. It needs a `clientSecret` in the config; without one, `revoke` rejects before sending anything.

The Basic header is built as for the token endpoint ([RFC 6749 section 2.3.1](https://tools.ietf.org/html/rfc6749#section-2.3.1)): the client ID and secret are each form-urlencoded, joined with `:`, and base64-encoded from UTF-8.

#### Result

`revoke` runs in JavaScript with `fetch`, not in the native module. It resolves the `fetch` `Response` of the revocation request, also when the provider answers with an HTTP error, so check `response.ok`. If the revocation request cannot be sent, it rejects with `Error('Failed to revoke token')`, whose `cause` is the original error. A failure to fetch or parse the discovery document rejects with the original error, not wrapped.

Without a `revocationEndpoint` in `serviceConfiguration`, every call fetches the issuer's discovery document first. `customHeaders`, `additionalHeaders` and `connectionTimeoutSeconds` do not apply to `revoke`.
