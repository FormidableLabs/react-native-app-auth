---
sidebar_position: 3
---

# Configuration

This is your configuration object for the client. The config is passed into each of the methods
with optional overrides.

```js
const config = {
  issuer: '<YOUR_ISSUER_URL>',
  clientId: '<YOUR_CLIENT_ID>',
  redirectUrl: '<YOUR_REDIRECT_URL>',
  scopes: ['<YOUR_SCOPE_ARRAY>'],
};

const result = await authorize(config);
```

See specific example [configurations for your provider](/docs/category/providers).

In TypeScript, declare a config as `AuthConfiguration`. A config with `skipCodeExchange: true` is a `CodeAuthConfiguration`, and one whose flag is only known at runtime is an `AnyAuthConfiguration`; the type decides what `authorize` returns (see [Authorization](./authorization#result)).

## API

- **issuer** - (`string`) base URI of the authentication server. If no `serviceConfiguration` (below) is provided, issuer is a mandatory field, so that the configuration can be fetched from the issuer's [OIDC discovery endpoint](https://openid.net/specs/openid-connect-discovery-1_0.html).
- **serviceConfiguration** - (`object`) you may manually configure token exchange endpoints in cases where the issuer does not support the OIDC discovery protocol, or simply to avoid an additional round trip to fetch the configuration. If no `issuer` (above) is provided, the service configuration is mandatory. With explicit endpoints, the authorization response's `iss` parameter is not checked (see [Authorization](./authorization#the-iss-check)). On Android, that includes later calls that pass only the `issuer` after `prefetchConfiguration` was given both.
  - **authorizationEndpoint** - (`string`) _REQUIRED_ fully formed url to the OAuth authorization endpoint
  - **tokenEndpoint** - (`string`) _REQUIRED_ fully formed url to the OAuth token exchange endpoint
  - **revocationEndpoint** - (`string`) fully formed url to the OAuth token revocation endpoint. If you want to be able to revoke a token and no `issuer` is specified, this field is mandatory.
  - **registrationEndpoint** - (`string`) fully formed url to your OAuth/OpenID Connect registration endpoint. Only necessary for servers that require client registration.
  - **endSessionEndpoint** - (`string`) fully formed url to your OpenID Connect end session endpoint. If you want to be able to end a user's session and no `issuer` is specified, this field is mandatory.
- **clientId** - (`string`) _REQUIRED_ your client id on the auth server
- **clientSecret** - (`string`) client secret to pass to token exchange requests. :warning: Read more about [client secrets](/docs/client-secrets)
- **redirectUrl** - (`string`) _REQUIRED_ the url that links back to your app with the auth code. Depending on your [provider](/docs/category/providers), you may find that you need to add a trailing slash to your redirect URL.
- **scopes** - (`array<string>`) the scopes for your token, e.g. `['email', 'offline_access']`.
- **additionalParameters** - (`object`) additional parameters that will be passed in the authorization request.
  Must be string values! E.g. setting `additionalParameters: { hello: 'world', foo: 'bar' }` would add
  `hello=world&foo=bar` to the authorization request. On Android these parameters are also sent with the
  code exchange; on iOS they are not, and there is no option for exchange-only parameters.
  If you pass your own `state` in `additionalParameters`, the library uses it to tell sign-ins apart, so it
  must be different, unguessable and URL-safe every time. A redirect carrying an older `state` is ignored.
- **clientAuthMethod** - (`string`) how the client secret is sent to the token endpoint, on both platforms: `basic` (default) for HTTP Basic authentication (`client_secret_basic`), or `post` for the request body (`client_secret_post`). It applies to the code exchange and to refresh.
- **dangerouslyAllowInsecureHttpRequests** - (`boolean`) _ANDROID_ allows plain `http://` URLs, for testing against a local server. :warning: _Should not be used in production._ It does not relax TLS: `https://` URLs are always verified, so for a development server with a self-signed certificate use a [network security config](https://developer.android.com/privacy-and-security/security-config). This setting has no effect on iOS; to allow insecure HTTP requests there, add a [NSExceptionAllowsInsecureHTTPLoads exception](https://cocoacasts.com/how-to-add-app-transport-security-exception-domains) to your App Transport Security settings.
- **customHeaders** - (`object`) headers for the requests to one endpoint, on both platforms.
  - **authorize** - (`{ [key: string]: value }`) headers for the requests made before the browser opens, such as discovery.
  - **token** - (`{ [key: string]: value }`) headers for token requests (code exchange and refresh).
  - **register** - (`{ [key: string]: value }`) headers for registration requests.
- **additionalHeaders** - (`{ [key: string]: value }`) headers for every request the call makes, on both platforms. When both options set the same header, `customHeaders` wins.
- **useNonce** - (`boolean`) (default: true) optionally allows not sending the nonce parameter, to support non-compliant providers. To specify custom nonce, provide it in `additionalParameters` under the `nonce` key.
- **usePKCE** - (`boolean`) (default: true) optionally allows not sending the code_challenge parameter and skipping PKCE code verification, to support non-compliant providers.
- **skipCodeExchange** - (`boolean`) (default: false) just return the authorization response, instead of automatically exchanging the authorization code. This is useful if this exchange needs to be done manually (not client-side)
- **iosCustomBrowser** - (`'safari' | 'chrome' | 'opera' | 'firefox'`) (default: undefined) _IOS_ opens authorization in an external browser instead of `ASWebAuthenticationSession`. Needs the [AppDelegate setup](./manual-setup#define-openurl-callback-in-appdelegate), and for Chrome, Opera and Firefox an `LSApplicationQueriesSchemes` entry ([custom browsers](./manual-setup#custom-browsers)).
- **iosPrefersEphemeralSession** - (`boolean`) (default: `false`) _IOS_ indicates whether the session should ask the browser for a private authentication session.
- **connectionTimeoutSeconds** - (`number`) the request timeout in seconds. This must be a positive number. When absent, the platform default applies: 60 seconds on iOS and 15 seconds on Android.
- **warmAndPrefetchChrome** - (`boolean`) (default: `false`) _ANDROID_ used by [`prefetchConfiguration`](./prefetch) to warm up the browser.

Each call keeps its own options: headers, timeout, insecure flag, client secret and `clientAuthMethod` apply only to the call they are passed to, even while other calls run.

## Android browser options

- **androidUseAuthTab** - (`boolean`) (default: `true`) opens authorization and logout in an [Auth Tab](https://developer.chrome.com/docs/android/custom-tabs/guide-auth-tab) when the selected browser supports it (Chrome 137 or later), and in a Custom Tab otherwise. `false` always uses a Custom Tab.
- **androidTrustedWebActivity** - (`boolean`) (default: `false`) opens authorization as a [Trusted Web Activity](https://developer.chrome.com/docs/android/trusted-web-activity/). Only a Custom Tab can be one, so `true` keeps authorization on Custom Tabs even where the Auth Tab is supported. Logout has no Trusted Web Activity option.
- **androidPrefersEphemeralSession** - (`boolean`) (default: `false`) asks the browser for a private authentication session when supported.
- **androidAllowCustomBrowsers** - (`string[]`) (default: undefined) which browsers may be used. When absent or empty, any browser may be used. Otherwise, only an installed browser that matches one of these names:

  - `chromeCustomTab`, `firefoxCustomTab`, `samsungCustomTab`: that browser in a Custom Tab (or an Auth Tab, where supported).
  - `chrome`, `firefox`, `samsung`: that browser as a full browser app, with no tab, no Auth Tab and no warm-up.

  Unknown names are skipped. If no installed browser matches, the call rejects with `browser_not_found`.

Both paths need the redirect activity described in [Android setup](./manual-setup#android-setup): the library checks for it before it opens either one.
