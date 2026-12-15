# react-native-app-auth

## 10.0.0-next.2

### Patch Changes

- Android: a discovery that sends headers (`additionalHeaders`, or `customHeaders.authorize`) no longer reads or fills the shared discovery cache. Before, a document fetched with one call's headers, such as a tenant header, was served to later calls with other headers or none, and a call with headers could get a document fetched without them. iOS has no discovery cache. ([#1167](https://github.com/FormidableLabs/react-native-app-auth/pull/1167))

* Android: a `serviceConfiguration` endpoint whose port is not digits only, such as `https://issuer.example:abc/token`, now rejects with `configuration_error` before any network or browser step, as on iOS. Before, Android accepted it, and the call failed later. ([#1167](https://github.com/FormidableLabs/react-native-app-auth/pull/1167))

- Android: a token request answered with an HTTP error status now rejects with `token_exchange_failed` or `token_refresh_failed` and the message `HTTP status <code>`, unless the reply is a 4xx JSON object with a string `error` (an OAuth error response), which still gives that `error` as the code. Before, AppAuth-Android read any other error reply as a token response: one with an empty token field crashed the app, and one with tokens resolved the call. A 5xx reply with an OAuth `error`, and a 4xx reply whose `error` is not a string, now give the fallback code, as on iOS. ([#1167](https://github.com/FormidableLabs/react-native-app-auth/pull/1167))

* Android: a `prefetchConfiguration({ warmAndPrefetchChrome: true })` whose discovery answers after the module was invalidated (a JS reload, or the app closing) no longer warms up the browser again, so it no longer binds a browser service that nothing releases. ([#1167](https://github.com/FormidableLabs/react-native-app-auth/pull/1167))

- When `refresh` or `register` discovers the issuer's configuration, the discovery request now gets only `additionalHeaders` (with the call's timeout and `dangerouslyAllowInsecureHttpRequests`), on both platforms. `customHeaders.token` and `customHeaders.register` go only to the token and registration endpoints, as the docs say; before, they also went to the discovery document's host. At the endpoint, `customHeaders` still wins over `additionalHeaders`. `authorize` and `prefetchConfiguration` still send `customHeaders.authorize` to discovery. ([#1167](https://github.com/FormidableLabs/react-native-app-auth/pull/1167))

* Expo config plugin: a later `redirectUrls` entry that is a bare scheme, such as `oauthredirect`, now registers that scheme, as the first entry already did. Before, it stopped the prebuild with an error. ([#1167](https://github.com/FormidableLabs/react-native-app-auth/pull/1167))

- `error.nativeError` no longer holds the provider's response body, which could hold tokens or session data. On iOS, when the provider answers discovery, the token request or registration with an HTTP error, it is `HTTP status <code>`, and so is `error.message` for a 4xx reply whose `error` is not a string, which before was the whole body. On Android, when the reply to one of these requests is not JSON (for example an HTML error page from a proxy), it is `The response is not valid JSON`; before, it quoted the reply. An OAuth error response still gives its `error` as the code and its `error_description` as the message, and other causes (such as a timeout) keep their description. ([#1167](https://github.com/FormidableLabs/react-native-app-auth/pull/1167))

* A provider `error` in the authorization or logout redirect now counts only after the `state` check and, for `authorize`, the `iss` check (RFC 9207). A redirect with an `error` and a missing or mismatched `state` rejects with `authentication_error` (`end_session_failed` for logout), and one that fails the `iss` check rejects with `authentication_error`, on both platforms. Before, the unverified `error` became the rejection code. ([#1167](https://github.com/FormidableLabs/react-native-app-auth/pull/1167))

- `register` now always settles. A registration response without a non-empty string `client_id` rejects with `registration_failed` on both platforms, and so does one with `client_secret` but no `client_secret_expires_at`, or with only one of `registration_access_token` and `registration_client_uri`. On Android these responses left the promise pending forever (AppAuth-Android returned without calling back) or crashed the app on an empty `client_id`; on iOS a response without `client_id` resolved without `clientId`. A `client_secret_expires_at` of `0` stays valid. ([#1167](https://github.com/FormidableLabs/react-native-app-auth/pull/1167))

* A token response whose `access_token` is empty or not a string, whose `refresh_token` is not a string, or whose `id_token` is null, empty or not a string now rejects on both platforms: `authorize` and `resumePendingAuthorize` with `token_exchange_failed`, `refresh` with `token_refresh_failed`. The message names the field and holds nothing of the response. A `refresh_token` that is null or empty counts as absent. Before, on Android an empty token field crashed the app (AppAuth threw outside its callback) and JSON null became the string `"null"`; on iOS a non-string `id_token` was dropped and the exchange resolved without the ID token check. ([#1167](https://github.com/FormidableLabs/react-native-app-auth/pull/1167))

- A `token_type` in a token response that is neither a string nor null, such as a number, now rejects on both platforms: `authorize` and `resumePendingAuthorize` with `token_exchange_failed`, `refresh` with `token_refresh_failed`. Before, it gave `tokenType: "Bearer"`. A missing, null or empty `token_type` still gives `"Bearer"`. ([#1167](https://github.com/FormidableLabs/react-native-app-auth/pull/1167))

## 10.0.0-next.1

### Minor Changes

- The Expo config plugin now registers the scheme of every URL in `redirectUrls`, not only the first. On iOS each scheme goes into `Info.plist`. On Android the later schemes go into an intent filter of the library's redirect activity in the app's manifest. The plugin marks that entry with a `com.rnappauth.expo-plugin` meta-data item, and leaves any declaration of the activity without the marker, from the app or another plugin, as it is. Before, a redirect URL with a second scheme failed on Android with `configuration_error` and did not reach an iOS app. `ios.urlScheme` and `android.appAuthRedirectScheme` replace the first URL's scheme only, and later `http` or `https` URLs are skipped. A later entry with no valid scheme, such as `oauthredirect`, stops the prebuild with an error. ([#1165](https://github.com/FormidableLabs/react-native-app-auth/pull/1165))

* Support Swift Package Manager on iOS. The library ships `ios/Package.swift`, which React Native's SwiftPM autolinking (React Native 0.87 and later) uses as is, and declares its SwiftPM name, `ReactNativeAppAuth`, in `package.json` (`swiftpmConfig`). SwiftPM fetches AppAuth-iOS from its own package, 3.0.0 up to 4.0.0, and so resolves the latest 3.x release; CocoaPods stays on AppAuth-iOS 3.0.0, its last CocoaPods release. A Swift AppDelegate in a SwiftPM app can `import ReactNativeAppAuth` instead of using a bridging header. CocoaPods and Expo apps are unchanged. The package needs React Native's local binaries, the default of `react-native spm add`; React Native's remote package mode is not supported. ([#1165](https://github.com/FormidableLabs/react-native-app-auth/pull/1165))

### Patch Changes

- Android: `claims` and `claims_locales` in `authorize`'s `additionalParameters` now reach the authorization request. Before, AppAuth-Android refused them and the sign-in failed. Like the other browser-only parameters, they are no longer sent with the code exchange on Android. On both platforms, `authorize` now rejects a `claims` value that is not a JSON object with `configuration_error`. ([#1165](https://github.com/FormidableLabs/react-native-app-auth/pull/1165))

* A `serviceConfiguration` endpoint must be an absolute URL with a scheme and a non-empty host. One that is not, such as `oauth/token` or `https://:8443/token`, now rejects with `configuration_error` (`serviceConfiguration.<key> is not a URL`) before any network or browser step, on both platforms. Before, Android accepted any string and the call failed later, at the step that used the endpoint, with that step's code, and iOS accepted a relative path, and from iOS 17 nearly any string. Hosts such as `keycloak_dev`, `例え.jp` and `[::1]` are accepted on both; on iOS 16 and earlier, pass a non-ASCII host in punycode. Android still rejects a URL that `java.net.URI` cannot parse, such as a path with a space, which iOS accepts. ([#1165](https://github.com/FormidableLabs/react-native-app-auth/pull/1165))

- On Android, endpoints passed to `prefetchConfiguration` together with an `issuer` are no longer remembered for that issuer. A later call that passes only the `issuer` now runs discovery and checks the authorization response's `iss`, as on iOS. Before, it used the prefetched endpoints and skipped the check. ([#1165](https://github.com/FormidableLabs/react-native-app-auth/pull/1165))

* Android: after `prefetchConfiguration` with `warmAndPrefetchChrome: true`, the next Custom Tab that opens in the warmed-up browser uses the warm-up's session, so it can use the connection the warm-up prepared. Before, the tab opened on no session. The Auth Tab is unchanged. A warm-up that was released or replaced while its service callback ran no longer offers its session. ([#1165](https://github.com/FormidableLabs/react-native-app-auth/pull/1165))

- `customHeaders: {}` is now accepted as no custom headers, as its type allows. Before, it rejected with `configuration_error`. A `customHeaders` value that is not an object, such as a number or an array, still rejects. ([#1165](https://github.com/FormidableLabs/react-native-app-auth/pull/1165))

* Both platforms now read `token_type` and `expires_in` in a token response the same way. A missing or empty `token_type` gives `tokenType: "Bearer"` (RFC 6750) instead of rejecting with `token_exchange_failed` or `token_refresh_failed`; on Android an empty one no longer crashes the app. An `expires_in` sent as a string that holds only a decimal number, such as `"3600"`, now gives `accessTokenExpirationDate` on iOS too. Any other `expires_in` value gives no date (a JSON boolean on iOS still reads as 0 or 1 second, in AppAuth-iOS), and neither key stays in the additional parameters. ([#1165](https://github.com/FormidableLabs/react-native-app-auth/pull/1165))

## 10.0.0-next.0

### Major Changes

- 10.0 has breaking changes for every app. Read the [migration guide from 9.x to 10.0](https://commerce.nearform.com/open-source/react-native-app-auth/docs/next/migrating-to-v10) before you upgrade. ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

* Android now opens sign-in and logout in Chrome's Auth Tab by default where the browser supports it (Chrome 137+), and in a Custom Tab otherwise. Set `androidUseAuthTab: false` to keep Custom Tabs. `androidTrustedWebActivity: true` keeps Custom Tabs. An Auth Tab verification failure or timeout rejects with `authentication_error` (`end_session_failed` for logout). ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

- On Android, a browser step that ends without a result now rejects with `user_cancelled` when the browser had opened, otherwise with `authentication_failed` or `end_session_failed`, instead of leaving the call pending. A newer sign-in or logout is never lost to a browser step that is still closing. ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

* On Android, an explicit `serviceConfiguration` is always used even when a discovery document for the issuer is cached, and a document fetched by an insecure call is never served to a secure call. ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

- On Android, `dangerouslyAllowInsecureHttpRequests` now allows plain `http://` URLs only; `https://` certificates and host names are always verified. Use a network security config for development certificates. ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

* The Android module is now written in Kotlin, compiles for Java 17 and uses `androidx.browser` 1.10.0. ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

- On Android, while an authorize or logout waits in a Custom Tab, a redirect whose `state` belongs to another launch (for example the late redirect of a cancelled sign-in) is now dropped, and the flow keeps waiting, as iOS does for a redirect through the AppDelegate. Before, it closed the browser and rejected the waiting flow. A redirect to another path on the redirect scheme is dropped too, whatever its `state`. (On iOS the AppDelegate path ignores such a URL too; the default sign-in sheet closes and rejects with `user_cancelled`.) A redirect with no `state` to the flow's redirect URL still rejects the flow, with the provider's `error` or a state mismatch. With no flow waiting, the redirect still reaches `resumePendingAuthorize`. ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

* Android logout now honours `androidPrefersEphemeralSession` and `androidUseAuthTab`, and a logout that finishes after a JS reload or restart is dropped with a log warning. Pass logout the same ephemeral setting as authorize. ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

- On Android, a logout with no browser the app allows rejects with `browser_not_found`, and one whose browser the user closes rejects with `user_cancelled` (both were `end_session_failed`). ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

* Android no longer needs the `MainActivity.onActivityResult` patch: the library opens the browser from its own activity and keeps the result itself. Delete the patch; if it stays, `RNAppAuthModule.stashAuthorizationResult` is a deprecated no-op. `AUTHORIZATION_REQUEST_CODE` and `CUSTOM_TAB_PACKAGE_NAME` are deprecated. ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

- The Android redirect is now received by `com.rnappauth.RNAppAuthRedirectActivity`, and AppAuth's `RedirectUriReceiverActivity` is removed from the merged manifest. AppAuth's `AuthorizationManagementActivity` stays declared for other AppAuth clients in the app. Apps that re-declared AppAuth's receiver (for several schemes or an https redirect) must re-declare `com.rnappauth.RNAppAuthRedirectActivity` instead, with `tools:node="replace"` and the same intent filters. While the old receiver still takes the redirect, authorize and logout reject with `configuration_error`. ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

* On Android, authorize and logout now check that an activity in the app receives the redirect URL before opening a browser, on the Auth Tab and Custom Tabs paths alike, and reject with `configuration_error` naming the fix when none does. An https redirect used with the Auth Tab needs `RNAppAuthRedirectActivity` declared with an https filter. A redirect the Auth Tab cannot take rejects with `configuration_error` instead of crashing. ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

- The library no longer supplies a default `appAuthRedirectScheme` manifest placeholder. Set `manifestPlaceholders = [appAuthRedirectScheme: '<scheme>']` in `android/app/build.gradle`, or re-declare `com.rnappauth.RNAppAuthRedirectActivity`; otherwise the manifest merge fails. ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

* On Android, refresh sends `client_secret` in the request body only for `clientAuthMethod: 'post'`. With `basic` (the default) it goes in the Authorization header only. Set `post` if your provider needs the body secret. ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

- Android recovery after process death or a JS reload now works without the `MainActivity` patch, and a result is claimed once. A new `authorize` or `logout` discards an orphaned result with a log warning, so call `resumePendingAuthorize()` at startup before any `authorize()`. ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

* The iOS module is now written in Swift and depends on AppAuth-iOS `~> 3.0` (was `>= 1.7.6`). If another pod pins AppAuth below 3.0, update it or run `pod update AppAuth`. ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

- The config type now selects `authorize`'s result type: `AuthConfiguration` resolves `AuthorizeTokenResult`, `CodeAuthConfiguration` (`skipCodeExchange: true`) resolves `AuthorizeCodeResult`, and `AnyAuthConfiguration` resolves the `AuthorizeResult` union. A config typed `AuthConfiguration` with `skipCodeExchange: true` no longer compiles, and an untyped config with `skipCodeExchange: true` resolves the union, because TypeScript widens the flag to `boolean`; type it `CodeAuthConfiguration` or write `true as const`. ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

* The pages authorize and logout open in the browser, `authorizationEndpoint` and `endSessionEndpoint` (configured or discovered), must use `https://` on both platforms. An `http://` page rejects with `configuration_error` before the browser opens, unless `dangerouslyAllowInsecureHttpRequests` is `true`; there is no exception for `localhost`. Other schemes always reject. Custom-scheme redirect URLs are not affected. ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

  On Android, `prefetchConfiguration` with `warmAndPrefetchChrome` follows the same rule: it does not preload an `http://` authorization endpoint unless `dangerouslyAllowInsecureHttpRequests` is `true`, and it still warms up the browser.

- New `cancel()`: cancels the authorize or logout in flight and closes its browser. It resolves `true` and the flow rejects with `flow_cancelled`, or `false` when nothing was in flight or the code exchange had started. ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

* `clientAuthMethod` other than `'basic'` or `'post'` now rejects with `configuration_error` before any request. 9.x sent Basic authentication for any other value, such as `'none'` or `'client_secret_post'`. ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

- Values of the wrong type and non-string map entries now reject with `configuration_error` before any network or browser step, and `null` entries in parameter and header maps are dropped. On iOS a malformed endpoint URL rejects with `configuration_error` too; Android does not check endpoint URLs up front. ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

* Every call now reports a configuration error by rejecting with `configuration_error`; none throws synchronously. This covers the argument checks in JavaScript (9.x threw a plain `Error` without a `code` from `authorize`, `register`, `refresh` and `logout`), a missing configuration object (9.x: a `TypeError`) and the linking error. Messages are unchanged, and `isAppAuthError` is now true for these errors. `await` the call inside `try`/`catch`, or use `.catch()`. When the discovery document has no `revocation_endpoint`, `revoke` rejects with `service_configuration_fetch_error`. The package no longer depends on `invariant`. ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

- An absent `connectionTimeoutSeconds` now means the platform default (15 seconds on Android, 60 on iOS) instead of no timeout, and Android's code exchange honours the timeout. ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

* A `connectionTimeoutSeconds` of `0`, a negative number, `NaN` or `Infinity` now rejects the call with `configuration_error` before any request; 9.x accepted them. Pass a number greater than 0, or leave it out for the platform default. ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

- The Expo config plugin now loads `@expo/config-plugins` through the app's `expo` package, which is a new optional peer dependency (`expo >=57`). Isolated installs such as pnpm now work. ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

* The Expo config plugin no longer patches `MainActivity` on Android. Run `npx expo prebuild --clean` after upgrading; a leftover patch is harmless. ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

- The Expo config plugin now checks its options at prebuild. It stops with an error when no redirect scheme is given (for example, `redirectUrls` is missing or misspelled), when `redirectUrls` is not an array of strings, when an option name is unknown, or when a scheme is not a valid URL scheme. The `http`/`https` check now also covers `ios.urlScheme` and `android.appAuthRedirectScheme`, and a platform block without a scheme no longer removes the scheme from `redirectUrls` on that platform. An upper-case scheme gives a warning, because Android matches schemes case-sensitively. ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

* The Expo config plugin now fails prebuild when the first redirect URL has an `http` or `https` scheme, or none, instead of registering it as a custom scheme. On Android, `https` made the app's redirect activity claim every https link. Use a custom scheme, or set up an https (App Links) redirect by hand. ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

- Starting `authorize` or `logout` while either is in flight now rejects the new call with `authentication_in_progress` on both platforms. iOS used to replace the running flow, and Android checked authorize only. ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

* `customHeaders` and `additionalHeaders` now reject the call with `configuration_error` for a header name that is not an HTTP token or a value with a control character other than tab, before any request. On Android such a header crashed the app; if one reaches the connection, it now fails the call instead. ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

- `additionalHeaders` now applies on Android and `customHeaders` on iOS. When both set a header, `customHeaders` wins. ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

* `clientAuthMethod: 'post'` now works on iOS: the client secret goes in the request body for the code exchange and refresh. The option is no longer Android-only. ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

- On iOS with `iosCustomBrowser` and a custom-scheme redirect URL, a scene app that becomes active again without a redirect now rejects the sign-in or logout with `user_cancelled`, as Android does, instead of leaving the call pending. A redirect that arrives later is ignored. Flows with an `https` redirect URL, and apps without scenes, still wait for a redirect or `cancel()`. Mac Catalyst, which ignores `iosCustomBrowser`, is not affected. ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

* On iOS, `iosCustomBrowser: 'chrome'`, `'opera'` or `'firefox'` rejects with `browser_not_found` when the browser is not installed or its scheme is missing from `LSApplicationQueriesSchemes`, instead of falling back to the App Store. ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

- On iOS, the `RNAppAuthAuthorizationFlowManager` protocol on the AppDelegate is needed only for `iosCustomBrowser`. Without it, such a call rejects with `configuration_error` instead of crashing. Expo apps do not need it: the library's Expo AppDelegate subscriber forwards the URLs. ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

* On iOS, `dangerouslyAllowInsecureHttpRequests` is now enforced as on Android: without it, a request to a plain `http://` URL (discovery, also for logout, the code exchange, refresh, registration) fails before it is sent. An `http://` issuer rejects with `service_configuration_fetch_error`; an `http://` endpoint in `serviceConfiguration` rejects with the call's own code, and `error.nativeError` gives the reason. Pass the flag in development, and keep the App Transport Security exception. ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

- On iOS, logout rejects with `configuration_error` for a `postLogoutRedirectUrl` that is not a URL or a value of the wrong type, instead of crashing, and with `end_session_failed` when the response does not carry the request's `state` (with `iosCustomBrowser`, a response with another `state` is ignored). ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

* On iOS, a logout redirect that carries an OAuth `error` now rejects with that error as the code and `error_description` as the message, as on Android. Before, iOS resolved the logout. ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

- Mac Catalyst builds need a deployment target of 15.2, and logout now uses the Catalyst browser agent. ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

* On iOS, discovery, the code exchange, refresh and registration no longer follow HTTP redirects, as on Android, so headers and request bodies never go to another host (#1142). A 3xx response fails the call with its usual code. ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

- On iOS, the ID token from the code exchange is validated against the original request, so a wrong nonce rejects with `token_exchange_failed`. ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

* On iOS, the provider's OAuth `error` value is now passed through as the error code whatever it is, as on Android. ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

- On iOS, a JS reload now closes an open sign-in or logout sheet. ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

* On iOS, `resumeExternalUserAgentFlow(with:)` returns `true` for the waiting flow's redirect URL when its single `state` query parameter matches the flow, read as form-urlencoded, and for the flow's redirect URL with no `state`, which rejects the flow. For any other URL, or with no flow waiting, it returns `false` and settles nothing, so pass the URL on. A redirect with another `state` on the custom-browser path no longer rejects the flow. ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

- Documented the setup for scene-based iOS apps, such as the React Native 0.88 template: offer each URL and web user activity to `resumeExternalUserAgentFlow(with:)` from the `SceneDelegate`, and pass the declined ones to `RCTLinkingManager`'s scene methods. In a scene app the AppDelegate's URL methods are never called. ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

* The authorization response's `iss` parameter is now checked against the discovered issuer on both platforms: it must be present when discovery advertises `authorization_response_iss_parameter_supported`, and must match when present. A failure rejects with `authentication_error` before the code exchange. Explicit `serviceConfiguration` endpoints are not checked. On Android, endpoints passed to `prefetchConfiguration` together with an `issuer` are also used by later calls that pass only that `issuer`, so those calls are not checked either. ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

- Importing the package without the native module (Jest, web, Expo Go) no longer throws. A call that needs the module rejects with `configuration_error` and a linking message instead. On iOS and every other platform `prefetchConfiguration` and `resumePendingAuthorize` resolve `false` and `null` without calling native code. ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

* `BuiltInParameters` names the OIDC `login_hint` parameter. The misspelt `login_prompt` is gone. ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

- `EndSessionConfiguration` no longer requires `clientId`; one you still pass is accepted and not sent. Logout's browser options are typed. ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

* `logout` rejects with `configuration_error` ("The service configuration has no endSessionEndpoint") before it opens a browser when the service configuration has no end-session endpoint, whether the app passed the endpoints or discovery found none. iOS stopped on an assertion in Debug builds, and Android rejected with `end_session_failed`. ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

- On iOS, the native `NSError` domain is now `RNAppAuth`, with the original error in `userInfo.nativeError`; Android discovery errors now carry `nativeError`. ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

* Only the native classes that apps use are public. On Android: `RNAppAuthPackage`, `RNAppAuthModule` with its companion, `RNAppAuthActivity` and `RNAppAuthRedirectActivity`; the other Kotlin classes are `internal`. On iOS: the headers `RNAppAuth.h`, `RNAppAuthAuthorizationFlowManager.h` and `RNAppAuthAuthorizationFlowManagerDelegate.h`; the Swift types of the `react_native_app_auth` module are no longer public (apart from `RNAppAuthCoreBridge`, which the module's Objective-C++ code calls), and `RNAppAuthPresentation.h` and `RNAppAuthRedirects.h` are private headers. ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

- New `isAppAuthError()` narrows a caught value, and the error-code types are exported. The codes now include `configuration_error`, `authentication_in_progress`, `user_cancelled`, `flow_cancelled`, `invalid_request` and the OpenID Connect codes `login_required`, `interaction_required`, `consent_required` and `account_selection_required`. `AppAuthError.code` is typed `ErrorCode | (string & {})`: a provider can return any `error` string, and the library passes it through, so comparing with a code outside the union compiles. ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

* `idToken`, `refreshToken` and `accessTokenExpirationDate` are now optional on `AuthorizeTokenResult` and `RefreshResult`, matching what both platforms return: a value the provider did not send is left out (9.x returned `""` on iOS and `null` on Android). `RefreshResult.refreshToken` is never `null`. When a refresh result has no `refreshToken`, keep the one you sent; check `idToken` and `accessTokenExpirationDate` before you use them. `authorizeAdditionalParameters` and `tokenAdditionalParameters` are no longer optional on `AuthorizeTokenResult`: both are always present, an empty object at least, so only test mocks that build the result need updating. ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

- The package now ships CommonJS and ES module builds behind an `exports` map. Import from `react-native-app-auth` (or `react-native-app-auth/app.plugin.js` and `react-native-app-auth/package.json`); deep imports of other package files no longer resolve. ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

* Headers, timeouts, the insecure flag, the client secret and `clientAuthMethod` now apply only to the call they are passed to; a concurrent `refresh` no longer changes an `authorize` call's code exchange. ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

- `prefetchConfiguration` now resolves a boolean: on Android whether the configuration was fetched, and `false` on iOS. It no longer hangs, and the warm-up binds the browser that `androidAllowCustomBrowsers` selects and preloads the authorization endpoint. ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

* Registration `clientIdIssuedAt` and `clientSecretExpiresAt` are now correct dates on Android (were 1970 dates), and a secret that never expires leaves `clientSecretExpiresAt` out. ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

- A token result without `accessToken` or `tokenType` now rejects instead of resolving with the field missing: `authorize` and `resumePendingAuthorize` with `token_exchange_failed`, `refresh` with `token_refresh_failed`. A `skipCodeExchange` result without `authorizationCode` rejects with `authentication_failed`. Both platforms behave the same. ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

* `authorize` rejects `client_id`, `redirect_uri`, `response_type`, `scope`, `code_challenge` and `code_challenge_method` in `additionalParameters` on both platforms. iOS sent them as duplicates of the parameters the library sets; Android already refused them natively. `state` and `nonce` stay allowed as overrides. ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

- `additionalParameters` is now required in the types of `AuthorizeCodeResult`, `RefreshResult` and `RegistrationResponse`, as the two maps of `AuthorizeTokenResult` already were. Both platforms always return the map, empty when the provider sent no other parameters. A hand-built result, for example in a test mock, needs `additionalParameters: {}`. ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

* Results now have the same shape on both platforms: absent values are left out, `scopes` is always an array, the additional-parameter maps are flat string maps, and dates use one format. ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

- `revoke` with `includeBasicAuth` now builds the Authorization header as the token endpoint does: base64 of the UTF-8 bytes of the form-urlencoded client ID and secret. The old encoding was lossy outside Latin-1. ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

* `revoke` with `includeBasicAuth: true` and no `clientSecret` now rejects before sending a request (it used to send `undefined` as the secret). ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

- `revoke` now follows the https rule of the other calls on both platforms: it sends nothing to a plain `http://` issuer or revocation endpoint unless `dangerouslyAllowInsecureHttpRequests` is `true`. A configured `http://` issuer or endpoint rejects with `configuration_error`, and an `http://` endpoint from the discovery document rejects with `revoke_failed`. Other schemes are always refused. `revoke`'s config type accepts the flag. ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

* `revoke` now sends its request from the native module on both platforms, like the other calls, and follows no HTTP redirect: a 3xx answer rejects with `revoke_failed`. If your provider redirects the revocation URL, put the final URL in `serviceConfiguration.revocationEndpoint`. 9.x used React Native's `fetch`, which followed redirects and sent the token, and with `includeBasicAuth` the client credentials, to the new address. `revoke` therefore needs the native module: without it (Jest without a mock, web, Expo Go) it rejects with the linking `configuration_error`. ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

  `revoke` now resolves with no value when the revocation endpoint answers 2xx, and rejects with the new code `revoke_failed` for any other status (the message names it), for a request that cannot be sent (the platform's message is in `nativeError`) and on its timeout. 9.x resolved the `fetch` `Response`, also for HTTP errors. Discovery failures, including a document without a `revocation_endpoint`, reject with `service_configuration_fetch_error`, and an issuer with a trailing slash no longer gives a `//.well-known` URL. `revoke` now reads `connectionTimeoutSeconds` and bounds each request with it (default 15 seconds on both platforms; 9.x had none on Android). Its configuration type is exported as `RevokeAuthConfiguration`.

- With `skipCodeExchange: true`, the result now includes the `nonce` sent with the request, on both platforms, so the server that exchanges the code can check the ID token's `nonce` claim. ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

* On Android, the `skipCodeExchange` result now uses `accessTokenExpirationDate` (was `accessTokenExpirationTime`) and includes `state`, as on iOS. ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

- Each sign-in is now identified by its `state`, and a redirect for an earlier sign-in is ignored. An app-supplied `additionalParameters.state` must be new, unguessable and URL-safe for every sign-in. ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

* The native module is now a Codegen TurboModule on both platforms and works with React Native's legacy module interop turned off. ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

- Closing the sign-in or logout browser now rejects with `user_cancelled` on both platforms (for sign-in it was `authentication_failed` on iOS and `authentication_error` on Android; for logout, `end_session_failed` on both). On iOS, a failure to present the sheet rejects with `authentication_failed` or `end_session_failed`. ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

* `prefetchConfiguration` and `resumePendingAuthorize` now check the configuration on every platform before they resolve `false` and `null` on iOS. An invalid configuration rejects with `configuration_error` on iOS too, so it is found before an Android test. ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

### Minor Changes

- `BuiltInParameters.prompt` also accepts any string, so space-separated OIDC values such as `'login consent'` compile. ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

* `resumePendingAuthorize` now takes `additionalHeaders` and sends them with the recovered code exchange, as `authorize` does. It checks them like the other header options. ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

### Patch Changes

- Android: the library manifest no longer sets `package`; the Gradle `namespace` sets it. App builds no longer warn about it. ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

* Android: a `connectionTimeoutSeconds` below 0.001 now gives a 1 ms timeout. Before, it rounded down to 0 ms, which Android reads as no timeout, so a stalled request never settled. ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

- Android: token exchange, refresh and registration no longer bind the browser's Custom Tabs service on every call. ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

* An empty string in `serviceConfiguration` now counts as a missing endpoint. Without an `issuer`, `authorize`, `refresh`, `register`, `logout` and `revoke` reject with `configuration_error` before calling native. Before, `revoke` threw a `TypeError` and the other calls passed the empty endpoint to native. ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

- The Expo config plugin no longer loads a private file of `@expo/config-plugins`. ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

* On iOS, when the sign-in or logout sheet closes on a URL with the redirect URL's scheme that is not the redirect URL (for example another path), the flow now rejects with `user_cancelled`. Before, the sheet closed and the flow kept waiting until `cancel()`, and the next sign-in rejected with `authentication_in_progress`. ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

- The npm package now includes the `LICENSE` file. ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

* The npm package page shows a README again. ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

- `prepare` now also builds the Expo config plugin, so `npm pack`, `npm publish` and a git install always ship a plugin built from its current source. ([#1162](https://github.com/FormidableLabs/react-native-app-auth/pull/1162))

## 9.1.0

### Minor Changes

- Support Expo SDK 58. On iOS, an Expo AppDelegate subscriber now forwards redirect URLs and universal links to the library, so the config plugin no longer edits `AppDelegate.swift` or adds a bridging header. This fixes `expo prebuild` on SDK 58, whose AppDelegate template has no URL callbacks (#1158). Expo autolinking adds the subscriber's `ExpoAdapterRNAppAuth` pod; bare React Native apps are unchanged and keep their manual AppDelegate setup. On SDK 58 and later, `expo-build-properties` with `ios.enableSceneSupport` is no longer needed. After you upgrade an Expo app, run `npx expo prebuild --clean` to remove the `AppDelegate.swift` and bridging-header changes that the earlier plugin made. ([#1159](https://github.com/FormidableLabs/react-native-app-auth/pull/1159))

## 9.0.0

### Major Changes

- Require React Native 0.86+, iOS 15.1+, Android API 24+, and Expo SDK 57+ for the config plugin. Update the CLI example to React Native 0.87 and update the Expo development-build example to SDK 57. Applications on older React Native versions should remain on the 8.x release line. ([#1150](https://github.com/FormidableLabs/react-native-app-auth/pull/1150))

### Patch Changes

- Configure the Android redirect scheme in defaultConfig while preserving build-type-specific manifest placeholders, and recognize Kotlin imports with inline comments. ([#1150](https://github.com/FormidableLabs/react-native-app-auth/pull/1150))

* Preserve existing Kotlin imports when configuring Android authorization recovery, including imports with inline comments. ([#1150](https://github.com/FormidableLabs/react-native-app-auth/pull/1150))

- Respect configured Swift bridging headers, including inherited and configuration-specific paths, and use a fallback header when inheritance is empty. Preserve Gradle comments and ignore commented-out declarations and keys when adding Android redirect placeholders. Keep repeated plugin application idempotent. ([#1150](https://github.com/FormidableLabs/react-native-app-auth/pull/1150))

* Fix an iOS crash ("An OAuth redirect was sent to a OIDExternalUserAgentSession after it already completed") by not keeping an authorization or logout session that completed synchronously, and by forwarding at most one redirect to each session. ([#1152](https://github.com/FormidableLabs/react-native-app-auth/pull/1152))

- Set the Android Expo redirect placeholder without rewriting existing Gradle maps. Preserve empty maps, additive assignments, expression values, and unrelated placeholders, and keep repeated plugin application idempotent. ([#1150](https://github.com/FormidableLabs/react-native-app-auth/pull/1150))

* Register the iOS OAuth callback scheme in the generated Info.plist mod result, including when another Expo mod supplies a separate plist object. ([#1150](https://github.com/FormidableLabs/react-native-app-auth/pull/1150))

- Detect existing Kotlin activity-result callbacks regardless of whitespace or comments, ignore commented-out integration, and preserve formatted AppAuth forwarding calls. ([#1150](https://github.com/FormidableLabs/react-native-app-auth/pull/1150))

* Form-encode tokens and optional client IDs in revocation requests so special characters are sent unchanged to the provider. ([#1150](https://github.com/FormidableLabs/react-native-app-auth/pull/1150))

## 8.5.0

### Minor Changes

- Add `resumePendingAuthorize` to recover Android browser authorization after process termination, preserving client authentication and skipped code exchanges. Move Custom Tab preparation off the UI thread. ([#1146](https://github.com/FormidableLabs/react-native-app-auth/pull/1146))

### Patch Changes

- Prevent a delayed or repeated Android activity callback from replaying an already consumed authorization result, and preserve the completed flow's exchange options when another login starts concurrently. ([#1146](https://github.com/FormidableLabs/react-native-app-auth/pull/1146))

* Support scene-based iOS authorization and logout presentation while preserving legacy app windows and older iOS versions. ([#1148](https://github.com/FormidableLabs/react-native-app-auth/pull/1148))

## 8.4.1

### Patch Changes

- Fix Expo config plugin support for Swift AppDelegate templates that omit `public` before the AppDelegate class declaration, and correctly extract URL schemes from AppAuth redirect URLs that use a single slash. ([#1123](https://github.com/FormidableLabs/react-native-app-auth/pull/1123))

## 8.4.0

### Minor Changes

- Add `androidPrefersEphemeralSession` to request ephemeral Custom Tabs on Android when supported. ([#1100](https://github.com/FormidableLabs/react-native-app-auth/pull/1100))

  This also updates AndroidX Browser to 1.9.0, so Android projects now need min SDK 21+, compile SDK 36+, and Android Gradle Plugin 8.9.1+.

## 8.3.0

### Minor Changes

- Expose underlying native authorization errors on `error.nativeError` for debugging while keeping `error.message` user-safe. ([#886](https://github.com/FormidableLabs/react-native-app-auth/pull/886))

### Patch Changes

- Support Expo 55 AppDelegate declarations without the public class modifier. ([#1109](https://github.com/FormidableLabs/react-native-app-auth/pull/1109))

* Remove duplicate iOS auth `state` and `nonce` parameters. ([#974](https://github.com/FormidableLabs/react-native-app-auth/pull/974))

- Add missing RCTLinkingManager fallback for non-auth urls in iOS AppDelegate setup docs and example ([#1115](https://github.com/FormidableLabs/react-native-app-auth/pull/1115))

## 8.2.0

### Minor Changes

- Added support for passing response_mode as an additional parameter in the config. ([#1113](https://github.com/FormidableLabs/react-native-app-auth/pull/1113))

## 8.1.0

### Minor Changes

- Add expo config plugin ([#1097](https://github.com/FormidableLabs/react-native-app-auth/pull/1097))

## 8.0.3

### Patch Changes

- Update AGP and Android target/compile SDK ([#1024](https://github.com/FormidableLabs/react-native-app-auth/pull/1024))

## 8.0.2

### Patch Changes

- #1063 Updated getCustomBrowser: in RNAppAuth.m to explicitly check the return value of browser. If the value is not in the dictionary, it will return nil to trigger an ephemeral session. ([#1064](https://github.com/FormidableLabs/react-native-app-auth/pull/1064))

## 8.0.1

### Patch Changes

- Update AppAuth-iOS to version 1.7.6 ([#1039](https://github.com/FormidableLabs/react-native-app-auth/pull/1039))

## 8.0.0

### Major Changes

- Breaking change (iOS, Mac Catalyst): The boolean values `useNonce`, `usePCKE`, and `prefersEphemeralSession` are now handled correctly. Previously, they were all being interpreted as `false` regardless of their actual values, but now the intended (`true` or `false`) value is correctly marshalled from JavaScript to native. To preserve behaviour from before this breaking change, explicitly set them all to `false`. ([#1000](https://github.com/FormidableLabs/react-native-app-auth/pull/1000))

### Patch Changes

- fix hard crash if config object was incorrect ([#1010](https://github.com/FormidableLabs/react-native-app-auth/pull/1010))

## 7.2.0

### Minor Changes

- Updated the minimum version of AppAuth-iOS to 1.7.3 to meet the package's requirement, which includes the necessary privacy manifest. ([#971](https://github.com/FormidableLabs/react-native-app-auth/pull/971))

## 7.1.3

### Patch Changes

- Moves '@changesets/cli' from dependencies to devDependencies, so that it isn't downloaded for react-native-app-auth package users ([#945](https://github.com/FormidableLabs/react-native-app-auth/pull/945))

## 7.1.2

### Patch Changes

- Fix iosCustomBrowser not exchanging token ([`cb3b70a`](https://github.com/FormidableLabs/react-native-app-auth/commit/cb3b70a24cc02f46c72805a933ece66726e72213))

## 7.1.1

### Patch Changes

- Fix Android crash with NullPointerException ([`a437123`](https://github.com/FormidableLabs/react-native-app-auth/commit/a4371235f37894e2aede6645efef95cf26e4143f))

## 7.1.0

### Minor Changes

- Added `androidTrustedWebActivity` config to opt-in to EXTRA_LAUNCH_AS_TRUSTED_WEB_ACTIVITY ([#908](https://github.com/FormidableLabs/react-native-app-auth/pull/908))

## 7.0.0

### Minor Changes

- Added support for Chrome Trusted Web Activity ([#897](https://github.com/FormidableLabs/react-native-app-auth/pull/897))

### Patch Changes

- Fix order of parameters for register on iOS ([#804](https://github.com/FormidableLabs/react-native-app-auth/pull/804))

* Readme update for RN 0.68+ setup ([#900](https://github.com/FormidableLabs/react-native-app-auth/pull/900))

- Update README to link to Contributing guide ([#887](https://github.com/FormidableLabs/react-native-app-auth/pull/887))

* correct swift setup example code ([#775](https://github.com/FormidableLabs/react-native-app-auth/pull/775))

- Improve readability of method arguments be renaming `headers` argument to `customHeaders` ([#899](https://github.com/FormidableLabs/react-native-app-auth/pull/899))

* Fix support of setAdditionalParameters on logout method on Android ([#765](https://github.com/FormidableLabs/react-native-app-auth/pull/765))

- Update the Example app to RN 0.72 ([#896](https://github.com/FormidableLabs/react-native-app-auth/pull/896))

* Fix authorization state parameter in iOS when using custom configuration ([#847](https://github.com/FormidableLabs/react-native-app-auth/pull/847))

- Adding GitHub release workflow ([#853](https://github.com/FormidableLabs/react-native-app-auth/pull/853))

* Added Asgardeo configuration example ([#882](https://github.com/FormidableLabs/react-native-app-auth/pull/882))
