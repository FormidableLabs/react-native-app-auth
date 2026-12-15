---
sidebar_position: 7
---

# Prefetch (Android)

On Android, `prefetchConfiguration` fetches the discovery document ahead of time, so a later `authorize` starts faster. It is optional. On iOS it does nothing.

```js
import { prefetchConfiguration } from 'react-native-app-auth';

const config = {
  warmAndPrefetchChrome: true,
  issuer: '<YOUR_ISSUER_URL>',
  clientId: '<YOUR_CLIENT_ID>',
  redirectUrl: '<YOUR_REDIRECT_URL>',
  scopes: ['<YOUR_SCOPES_ARRAY>'],
};

const prefetched = await prefetchConfiguration(config);
```

It resolves a boolean: `true` when Android fetched (or already had) the configuration, and `false` when that failed. Development builds log why it failed. On iOS it checks the configuration, then resolves `false` without a request. An invalid configuration rejects with `configuration_error` on every platform, so you find it before you test on Android. Treat the value as information: `authorize` fetches the configuration itself when it needs to.

With `warmAndPrefetchChrome: true`, Android also warms up the browser that `authorize` would open for the same `androidAllowCustomBrowsers` and asks it to prepare the authorization endpoint, which warms up the connection to the authorization server. A browser chosen as a full app (`chrome`, `firefox`, `samsung`) is not warmed up. The next Custom Tab that opens in that browser uses the warm-up's session, so it can use that warmed-up connection. The Auth Tab opens without it.

A cached configuration is never used in place of an explicit `serviceConfiguration`, and a configuration fetched with `dangerouslyAllowInsecureHttpRequests` is never served to a call without it. A discovery that sends headers (`additionalHeaders`, or `customHeaders.authorize`) is not cached and does not use the cache, because the document can depend on them: with headers, `prefetchConfiguration` does not save `authorize` its own discovery.
