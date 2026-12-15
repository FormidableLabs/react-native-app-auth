---
sidebar_position: 6
---

# Registration

`register` performs [dynamic client registration](https://openid.net/specs/openid-connect-registration-1_0.html). If your provider supports it, it creates a client and returns a `clientId` to use in later calls.

```js
import { register } from 'react-native-app-auth';

const registerConfig = {
  issuer: '<YOUR_ISSUER_URL>',
  redirectUrls: ['<YOUR_REDIRECT_URL>', '<YOUR_OTHER_REDIRECT_URL>'],
};

const registerResult = await register(registerConfig);
```

#### registerConfig

- **issuer** or **serviceConfiguration** - as in the [configuration](./config#provider-endpoints). An explicit `serviceConfiguration` needs `authorizationEndpoint` and `tokenEndpoint` as well as `registrationEndpoint`, on both platforms
- **redirectUrls** - (`string[]`) Required. Every redirect URL your client will use.
- **responseTypes** - (`string[]`) the [OAuth 2.0 response types](https://openid.net/specs/oauth-v2-multiple-response-types-1_0.html) your client will use.
- **grantTypes** - (`string[]`) the [OAuth 2.0 grant types](https://oauth.net/2/grant-types/) your client will use.
- **subjectType** - (`string`) the [subject type](https://openid.net/specs/openid-connect-core-1_0.html#SubjectIDTypes) to request.
- **tokenEndpointAuthMethod** - (`string`) the `token_endpoint_auth_method` to register: how the client will authenticate at the token endpoint. Match it with `clientAuthMethod` in later calls (`client_secret_post` → `'post'`).
- **additionalParameters** - (`{ [name: string]: string }`) extra parameters for the registration request, such as `client_name`. Values must be strings.

- **customHeaders** - (`object`) as in the [configuration](./config#network-options); `register` holds the registration request's headers.
- **additionalHeaders**, **connectionTimeoutSeconds** - as in the [configuration](./config#network-options).
- **dangerouslyAllowInsecureHttpRequests** - (`boolean`) as in the [configuration](./config#network-options).

The library leaves out `responseTypes`, `grantTypes`, `subjectType` and `tokenEndpointAuthMethod` when you do not set them. The provider then applies its defaults; the registration spec's are `['code']`, `['authorization_code']` and `'client_secret_basic'`.

#### registerResult

- **clientId** - (`string`) the assigned client ID
- **clientIdIssuedAt** - (`string`, optional) when the client ID was issued, as an ISO 8601 date
- **clientSecret** - (`string`, optional) the assigned client secret
- **clientSecretExpiresAt** - (`string`, optional) when the client secret expires, as an ISO 8601 date. Absent when the secret never expires (the provider sent `0`) or there is no `clientSecret`.
- **registrationClientUri** - (`string`, optional) the URL for later operations on this registration
- **registrationAccessToken** - (`string`, optional) the token for `registrationClientUri`. Present when `registrationClientUri` is.
- **tokenEndpointAuthMethod** - (`string`, optional) the client authentication method the provider assigned
- **additionalParameters** - (`{ [name: string]: string }`) other parameters from the registration response. Always present; empty when there were none.

A registration response without a non-empty string `client_id`, with `client_secret` but no `client_secret_expires_at`, or with only one of `registration_access_token` and `registration_client_uri`, rejects with `registration_failed` on both platforms.
