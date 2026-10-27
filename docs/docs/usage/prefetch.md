---
sidebar_position: 10
---

# Android Prefetch

This will prefetch the authorization service configuration. Invoking this function is optional and will speed up calls to authorize. This is only supported on Android.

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

It resolves a boolean: `true` when Android fetched (or already had) the configuration, and `false` when that failed. Development builds log why it failed. On iOS it does nothing and resolves `false`. Treat the value as information: `authorize` fetches the configuration itself when it needs to.

With `warmAndPrefetchChrome: true`, Android also warms up the browser that `authorize` would open for the same `androidAllowCustomBrowsers` and preloads the authorization endpoint. A browser chosen as a full app (`chrome`, `firefox`, `samsung`) is not warmed up.

A cached configuration is never used in place of an explicit `serviceConfiguration`, and a configuration fetched with `dangerouslyAllowInsecureHttpRequests` is never served to a call without it.
