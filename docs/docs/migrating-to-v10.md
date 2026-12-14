---
sidebar_position: 1.5
---

# Migrating from 9.x to 10.0

10.0 rewrites the native modules: Android in Kotlin, iOS in Swift, both as a TurboModule, and both following the same rules for each flow. Most apps need a few setup changes and a look at how they read results and error codes. This page lists every change an app can notice: what changed, who is affected, and what to do.

The supported floors are unchanged: React Native 0.86+, iOS 15.1+, Android API 24+, Expo SDK 57+ (development builds).

## Quick checklist

- **Install:** `npm install react-native-app-auth@^10` (or `yarn add`; in Expo, `npx expo install react-native-app-auth`), then `cd ios && pod install`, then rebuild both native apps. A JavaScript reload does not load the new native code.
- **Android:** delete the `MainActivity` patch; make sure `appAuthRedirectScheme` is set, or rename a re-declared AppAuth redirect activity to `com.rnappauth.RNAppAuthRedirectActivity`.
- **iOS:** run `pod update AppAuth` if another pod held AppAuth below 3.0. In a scene app that uses `iosCustomBrowser`, universal-link redirects or `Linking`, make sure the `SceneDelegate` offers each URL to the library ([details](#scene-apps-forward-urls-from-the-scenedelegate)).
- **Expo:** run `npx expo prebuild --clean`.
- **Results:** `idToken`, `refreshToken` and `accessTokenExpirationDate` can be absent. After `refresh`, keep the old refresh token when the result has none. Every `additionalParameters` map is always present.
- **Errors:** a closed browser is now `user_cancelled` on both platforms. Configuration errors reject with `configuration_error` and never throw synchronously.
- **Android:** sign-in opens in an Auth Tab on recent Chrome; set `androidUseAuthTab: false` to keep Custom Tabs.
- **Revoke:** `revoke` resolves nothing and rejects with `revoke_failed` when the endpoint does not answer 2xx, a redirect included; stop reading a `Response`. It now runs in the native module, so mock it in Jest ([example](#importing-without-the-native-module)).
- **Plain `http://` in development:** pass `dangerouslyAllowInsecureHttpRequests: true` to every call, `revoke` included. iOS now enforces it, `revoke` enforces it on both platforms, and so do the authorization and end-session pages the browser opens.

## Upgrading with a coding agent

Every section below has the same three parts: **What changed**, **Who is affected** and **What to do**. A coding agent can work through them one by one. Give it this page and a prompt like this one, and review its changes as you would any other upgrade:

```text
Upgrade this app from react-native-app-auth 9.x to 10.0.
Read the migration guide first:
https://commerce.nearform.com/open-source/react-native-app-auth/docs/next/migrating-to-v10

1. Install the new version and do every step of the "Quick checklist".
2. For each "###" section, decide from this app's code whether "Who is affected"
   applies. Make the "What to do" change only where it does, and list the
   sections you skipped with the reason.
3. Search the app for these, as each one points to a section:
   - `onActivityResult`, `stashAuthorizationResult` (Android `MainActivity` patch)
   - `RedirectUriReceiverActivity`, `appAuthRedirectScheme` (Android redirect setup)
   - `resumeExternalUserAgentFlow`, `RNAppAuthAuthorizationFlowManager` (iOS redirect setup)
   - code that reads `error.message` or `error.code` from this library (error codes)
   - `revoke(` (it resolves nothing now)
   - `refreshToken`, `idToken`, `accessTokenExpirationDate` (they can be absent)
   - `state` in `additionalParameters` (it must be new for every sign-in)
   - `dangerouslyAllowInsecureHttpRequests` and any `http://` provider URL
4. Do not change provider settings, client IDs or secrets. Ask me instead.
5. Rebuild both native apps (`pod install` first on iOS). A JavaScript reload
   does not load the new native code. Then tell me which sign-in, refresh,
   revoke and logout flows to test on each platform.
```

The agent cannot sign in to your provider or check the result on a device. Run the sign-in, refresh, revoke and logout flows yourself on iOS and Android before you ship.

## Dependencies

### AppAuth-iOS 3.0

- **What changed:** the pod depends on AppAuth-iOS `~> 3.0` (9.x: `>= 1.7.6`). The iOS module is now Swift.
- **Who is affected:** apps where another pod pins AppAuth below 3.0.
- **What to do:** update that pod, or run `pod update AppAuth`. Carthage and hand-linked AppAuth are no longer documented.
- **Note:** `pod install` prints `[!] AppAuth has been deprecated`. AppAuth-iOS has deprecated its CocoaPods distribution, and 3.0.0 is its last CocoaPods release. The pod still installs and builds; no action is needed.

### Swift Package Manager

- **What changed:** apps in React Native's Swift Package Manager mode (React Native 0.87 and later) can install the library. SwiftPM resolves AppAuth-iOS 3.0.0 up to, but not including, 4.0.0, so it gets AppAuth-iOS releases after 3.0.0. CocoaPods keeps AppAuth-iOS 3.0.0.
- **Who is affected:** apps that use Swift Package Manager. 9.x needed `spm scaffold` and hand edits there.
- **What to do:** follow [Manual setup](./usage/manual-setup#swift-package-manager). The package needs React Native's local binaries, the default of `react-native spm add`; React Native's remote package mode (`RN_SPM_REMOTE_URL`) is not supported. CocoaPods and Expo apps: nothing.

### Android build

- **What changed:** the Android module is Kotlin, compiled for Java 17, and uses `androidx.browser` 1.10.0 for the Auth Tab. AppAuth-Android stays at 0.11.1.
- **Who is affected:** apps that force an older `androidx.browser`.
- **What to do:** allow `androidx.browser` 1.10.0.

### Native classes

- **What changed:** only the native classes that apps use are public. Android: `RNAppAuthPackage`, `RNAppAuthModule` (its companion keeps `NAME` and the deprecated `stashAuthorizationResult`), `RNAppAuthActivity` and `RNAppAuthRedirectActivity`. iOS: the headers `RNAppAuth.h`, `RNAppAuthAuthorizationFlowManager.h` and `RNAppAuthAuthorizationFlowManagerDelegate.h`. The other Kotlin classes are `internal`, and the Swift types of the `react_native_app_auth` module are not public, apart from `RNAppAuthCoreBridge`, which the module's Objective-C++ code calls and apps do not use.
- **Who is affected:** native code that used classes inside the library other than those above.
- **What to do:** use the JavaScript API, or the classes above.

### Package entry points

- **What changed:** the package publishes CommonJS and ES module builds behind an `exports` map. Only `react-native-app-auth`, `react-native-app-auth/app.plugin.js` and `react-native-app-auth/package.json` resolve; deep imports of other files do not.
- **Who is affected:** code that imports files inside the package.
- **What to do:** import from `react-native-app-auth`.

### Expo: `expo` is an optional peer

- **What changed:** the config plugin loads `@expo/config-plugins` through your app's `expo` package. `expo >=57` is an optional peer dependency. Isolated installs such as pnpm now work.
- **Who is affected:** nobody who uses Expo SDK 57+. Without `expo`, the plugin fails with an error naming SDK 57.
- **What to do:** nothing.

## Android setup

### The `MainActivity` patch is gone

- **What changed:** the library opens the browser from its own activity and keeps results itself, so the 9.x `onActivityResult` override that called `RNAppAuthModule.stashAuthorizationResult` is not needed. `stashAuthorizationResult` is a deprecated no-op; `AUTHORIZATION_REQUEST_CODE` and `CUSTOM_TAB_PACKAGE_NAME` are deprecated. The Expo plugin no longer adds the patch.
- **Who is affected:** bare Android apps that added it; Expo apps until their next clean prebuild.
- **What to do:** delete the override (or run `npx expo prebuild --clean`). Left in place, it compiles with a deprecation warning and does nothing.

### `appAuthRedirectScheme` has no default

- **What changed:** the library no longer supplies a default `appAuthRedirectScheme`. Its redirect activity's intent filter uses the placeholder, so the manifest merge fails when the app neither sets it nor re-declares the activity.
- **Who is affected:** apps that never set the placeholder, for example apps with only https redirects that re-declared AppAuth's receiver.
- **What to do:** set `manifestPlaceholders = [appAuthRedirectScheme: '<scheme>']`, or re-declare the redirect activity (next entry). See [Android setup](./usage/manual-setup#android-setup).

### Re-declare `RNAppAuthRedirectActivity`, not AppAuth's receiver

- **What changed:** the redirect is received by `com.rnappauth.RNAppAuthRedirectActivity`. AppAuth's `RedirectUriReceiverActivity` is removed from the merged manifest. AppAuth's `AuthorizationManagementActivity` stays, so another AppAuth client in the app keeps working, but this library no longer opens it. If an app still declares AppAuth's receiver for the redirect (the 9.x pattern for several schemes or https), authorize and logout reject with `configuration_error` before opening a browser.
- **Who is affected:** apps with `net.openid.appauth.RedirectUriReceiverActivity` in their `AndroidManifest.xml`.
- **What to do:** rename it to `com.rnappauth.RNAppAuthRedirectActivity`, keep `tools:node="replace"` and the intent filters.

### The redirect receiver is checked before the browser opens

- **What changed:** authorize and logout first check that an activity in the app receives the redirect URL, on the Custom Tabs and the Auth Tab path alike. If none does, they reject with `configuration_error`, naming the placeholder and the activity. An https redirect used with the Auth Tab also needs the activity declared with an https filter. An Auth Tab redirect the tab cannot take rejects with `configuration_error` instead of crashing.
- **Who is affected:** apps with a missing or mismatched redirect filter, which used to fail later or hang.
- **What to do:** make the redirect URL's scheme (and host, for https) match a filter on `RNAppAuthRedirectActivity`.

## iOS setup

### Scene apps forward URLs from the `SceneDelegate`

- **What changed:** nothing in the library; the React Native 0.88 template uses scenes, and in a scene app UIKit never calls the AppDelegate's URL methods. The 9.x AppDelegate snippet alone then does nothing.
- **Who is affected:** apps with a `SceneDelegate` that use `iosCustomBrowser`, universal-link redirects, or `Linking`. Sign-in through the default `ASWebAuthenticationSession` does not need the forwarding.
- **What to do:** add the `SceneDelegate` forwarding from [Manual setup](./usage/manual-setup#scene-apps), then you can remove the AppDelegate URL methods. If your `SceneDelegate` already passes each URL to AppDelegate methods that offer it to the library first, it works unchanged. The AppDelegate keeps the protocol and its property. The snippet's `RCTLinkingManager.scene` methods need React Native 0.88; Manual setup gives the 0.86 and 0.87 lines.

### The AppDelegate protocol is only needed for custom browsers

- **What changed:** `RNAppAuthAuthorizationFlowManager` on the AppDelegate is needed only when you use `iosCustomBrowser` (and for redirects that come back as links). Without it, such a call rejects with `configuration_error`; 9.x crashed. Expo apps do not need it: the library's Expo AppDelegate subscriber forwards the URLs.
- **Who is affected:** nobody negatively.
- **What to do:** nothing. Keep the protocol if you use custom browsers.

### `resumeExternalUserAgentFlow(with:)` takes only its own redirect

- **What changed:** it returns `true` for the waiting flow's redirect URL (scheme, host, port and path; not the query) with exactly one `state` query parameter equal to the flow's state, read as form-urlencoded (`+` is a space), and for that redirect URL with no `state`, which rejects the flow with the provider's `error` or a state mismatch. A URL with another `state`, or more than one, returns `false` and settles nothing: on the custom-browser path the flow keeps waiting. Any other URL, or no flow waiting, returns `false`.
- **Who is affected:** apps whose URL handler relies on the return value.
- **What to do:** pass every URL it declines to your own handling, as the snippets do.

### Custom browsers need `LSApplicationQueriesSchemes`

- **What changed:** `iosCustomBrowser: 'chrome'`, `'opera'` or `'firefox'` checks the browser's scheme itself. When the browser is missing, or its scheme is not in `LSApplicationQueriesSchemes`, the call rejects with `browser_not_found`. There is no App Store fallback.
- **Who is affected:** apps that use those browsers.
- **What to do:** add `googlechromes`, `opera-https` or `firefox` to `LSApplicationQueriesSchemes`, and handle `browser_not_found`.

### Leaving a custom browser rejects with `user_cancelled`

- **What changed:** with `iosCustomBrowser` and a custom-scheme redirect URL, a scene app that becomes active again without a redirect rejects the call with `user_cancelled`, as Android does when the browser closes. In 9.x the call stayed pending. With an `https` (universal-link) redirect URL, or in an app without scenes, the flow still waits for a redirect. Mac Catalyst ignores `iosCustomBrowser`, so this does not apply there.
- **Who is affected:** apps that use `iosCustomBrowser`.
- **What to do:** handle `user_cancelled`. For `https` redirect URLs or apps without scenes, offer a way to call `cancel()`.

### Multi-window and several hosts

- **What changed:** documented limits. One authorize or logout per app at a time. Several React Native hosts cannot each use custom browsers. On iPad with several foreground windows and no foreground AppDelegate window, authorize rejects with `authentication_failed`.
- **Who is affected:** iPad multi-window apps and apps with several React Native hosts.
- **What to do:** start sign-in from the active window.

### A JS reload closes the sheet

- **What changed:** a JS reload closes an open sign-in or logout sheet and settles nothing. iOS has no process-death recovery; `resumePendingAuthorize()` resolves `null`.
- **Who is affected:** development builds.
- **What to do:** nothing.

### Mac Catalyst

- **What changed:** Catalyst builds need a deployment target of 15.2. Logout uses the Catalyst browser agent (9.x had none).
- **Who is affected:** Catalyst apps.
- **What to do:** set the deployment target to 15.2. Catalyst is compile-checked only.

## Expo

### SDK 58 support, without AppDelegate changes

- **What changed:** since 9.1.0, the plugin no longer edits `AppDelegate.swift` or adds a bridging header. Expo autolinking installs the library's `ExpoAdapterRNAppAuth` pod, whose AppDelegate subscriber receives redirect URLs and universal links from Expo's AppDelegate and scene delegate. This works on the SDK 58 template, where 9.0 failed to prebuild, and on SDK 57 with or without scenes. The order of `react-native-app-auth` and `expo-build-properties` in the plugins array no longer matters. `enableSceneSupport` is not needed on SDK 58; keep it on SDK 57 scene apps.
- **Who is affected:** Expo apps on 9.0 or earlier. Apps on 9.1 already have this change.
- **What to do:** when you upgrade from 9.0 or earlier, run `npx expo prebuild --clean` to remove the changes that the earlier plugin made to `AppDelegate.swift` and the bridging header. If your `AppDelegate.swift` overrides the URL methods, call `super` there.

### `Linking` also receives the redirect on SDK 58

- **What changed:** since 9.1.0, on SDK 58 with `iosCustomBrowser`, JavaScript's `Linking` also receives the redirect URL the library handled, because Expo's scene forwarding ignores the subscriber's answer. The default browser and Android are not affected.
- **Who is affected:** SDK 58 apps that use `iosCustomBrowser` and route deep links in JavaScript.
- **What to do:** ignore the OAuth redirect URL in your deep-link handling.

### The plugin checks its options

- **What changed:** the config plugin checks its options at prebuild. It fails when no redirect scheme is given (for example, `redirectUrls` is missing or misspelled), when `redirectUrls` is not an array of strings, when an option name is unknown, or when a scheme is not a valid URL scheme. An upper-case scheme gives a warning.
- **Who is affected:** Expo apps with a misspelled or mistyped plugin option.
- **What to do:** fix the option the error names.

### The plugin refuses an `http` or `https` redirect scheme

- **What changed:** prebuild fails when the first entry of `redirectUrls`, `ios.urlScheme` or `android.appAuthRedirectScheme` has an `http` or `https` scheme, or when no scheme is given. 9.x registered `https` as a custom scheme, so Android offered the app for every https link.
- **Who is affected:** Expo apps whose first redirect URL is a web URL.
- **What to do:** put a custom-scheme redirect URL first, or set up an https (App Links) redirect by hand as in [Manual setup](./usage/manual-setup#several-schemes-or-an-https-app-links-redirect).

### Every redirect URL scheme is registered

- **What changed:** the plugin registers the scheme of every URL in `redirectUrls`, not only the first. On iOS each scheme goes into `Info.plist`. On Android the later schemes go into an intent filter of the library's redirect activity, unless the app's manifest declares that activity itself. 9.x registered only the first scheme. Later `http` or `https` URLs are skipped. Every entry is read the same way: the scheme is the text before the first `:`, or the whole entry when it has none, so a bare `oauthredirect` registers the `oauthredirect` scheme in any position. A later entry with no valid scheme, such as `:/cb`, stops the prebuild.
- **Who is affected:** Expo apps with more than one URL in `redirectUrls`.
- **What to do:** nothing usually. Fix a later entry the prebuild error names.

## Authorize and the browser

### Auth Tab by default on Android

- **What changed:** `androidUseAuthTab` defaults to `true`, for authorize and logout. Where the browser supports it (Chrome 137+), the flow opens in an Auth Tab; otherwise in a Custom Tab. `androidTrustedWebActivity: true` keeps Custom Tabs. An Auth Tab verification failure or timeout rejects with `authentication_error` (`end_session_failed` for logout).
- **Who is affected:** Android apps on recent Chrome.
- **What to do:** nothing for most apps. Set `androidUseAuthTab: false` to keep Custom Tabs. See [Android browser options](./usage/config#android-browser-options).

### `iss` is checked

- **What changed:** with discovery, the authorization response's `iss` parameter is checked: it must be present when discovery advertises `authorization_response_iss_parameter_supported`, and must equal the discovered issuer when present. Otherwise the call rejects with `authentication_error` and no code exchange happens, also when the response carries the provider's `error`. A provider `error` with a missing or mismatched `state` rejects with `authentication_error` (`end_session_failed` for logout) too: 9.x used the unverified `error` as the code. There is no switch. Explicit `serviceConfiguration` endpoints are not checked.
- **Who is affected:** apps whose provider sends a wrong `iss`.
- **What to do:** nothing for compliant providers. A provider whose discovery publishes a template issuer, such as Microsoft Entra ID's `common` and `organizations` endpoints (`https://login.microsoftonline.com/{tenantid}/v2.0`), does not send `iss` today, so the check does not apply. If it starts sending the tenant's issuer, a discovery config would reject; use explicit `serviceConfiguration` endpoints for such providers, as the [Microsoft Entra ID page](./providers/microsoft-entra-id#multi-tenant-common-organizations) already recommends. Azure AD B2C publishes a different issuer from the URL you pass; that is fine, see [its page](./providers/azure-active-directory-b2c#the-iss-check).

### One flow at a time

- **What changed:** a second `authorize` or `logout` while either is in flight rejects with `authentication_in_progress`. iOS 9.x silently replaced the first flow; Android 9.x checked authorize only.
- **Who is affected:** apps that can start sign-in twice, or log out during sign-in.
- **What to do:** guard the UI, or call `cancel()` first.

### New: `cancel()`

- **What changed:** `cancel()` cancels the authorize or logout in flight and closes its browser. It resolves `true` and the flow rejects with `flow_cancelled`; it resolves `false` when idle or during the code exchange, which then completes.
- **Who is affected:** nobody; it is new.
- **What to do:** use it to abandon a flow. See [Cancelling a flow](./usage/authorization#cancelling-a-flow).

### Your own `state` must be new for every sign-in

- **What changed:** if you pass your own `state` in `additionalParameters`, the library uses it to tell sign-ins apart, so it must be different, unguessable and URL-safe every time. A redirect carrying an older `state` is ignored, and the flow keeps waiting. A redirect with no `state` rejects the flow. Both platforms read the redirect's `state` as form-urlencoded, so `+` is a space. On Android this is new: 9.x closed the browser and rejected the flow for a redirect with another `state`, and now the redirect is dropped, as is a redirect to another path of the redirect scheme.
- **Who is affected:** apps that pass their own `state`.
- **What to do:** generate a new `state` for every sign-in. Never reuse a fixed value.

### Built-in parameters cannot be set in `additionalParameters`

- **What changed:** `authorize` rejects `client_id`, `redirect_uri`, `response_type`, `scope`, `code_challenge` and `code_challenge_method` in `additionalParameters` before opening the browser. iOS sent them a second time; Android already refused them. `state` and `nonce` stay allowed as overrides.
- **Who is affected:** apps that pass one of these keys in `additionalParameters`.
- **What to do:** set them through `clientId`, `redirectUrl` and `scopes`, and leave PKCE to `usePKCE`.

### `claims` must be a JSON object

- **What changed:** `authorize` rejects an `additionalParameters.claims` that is not the JSON text of an object with `configuration_error`, on both platforms. On Android, `claims` and `claims_locales` now reach the sign-in; 9.x Android failed when either was set.
- **Who is affected:** apps that pass `claims` or `claims_locales`.
- **What to do:** pass `JSON.stringify` of an object, such as `JSON.stringify({ id_token: { acr: null } })`.

### Options belong to each call

- **What changed:** headers, timeouts, the insecure flag, the client secret and `clientAuthMethod` apply only to the call they are passed to. A `refresh` during an `authorize` no longer changes that authorize's code exchange.
- **Who is affected:** apps that run calls concurrently with different options.
- **What to do:** nothing.

### Both header options on both platforms

- **What changed:** `additionalHeaders` now applies on Android and `customHeaders` on iOS. When both set a header, `customHeaders` wins. Discovery for `refresh` and `register` gets only `additionalHeaders`: `customHeaders.token` and `customHeaders.register` go only to their endpoint (9.x on Android also sent them to discovery).
- **Who is affected:** apps that set a header option for one platform only.
- **What to do:** check those headers are fine on the other platform.

### Header names and values are checked

- **What changed:** `authorize`, `refresh`, `register`, `prefetchConfiguration` and `resumePendingAuthorize` check `customHeaders` and `additionalHeaders` before any request. A header name that is not an HTTP token, or a value with a control character other than tab, rejects the call with `configuration_error`. On Android, such a header crashed the app. A header the Android connection still refuses, such as one with a non-ASCII value, now fails the call instead. An empty `customHeaders: {}` means no custom headers.
- **Who is affected:** apps that build header names or values from user input or other loose data.
- **What to do:** send valid header names and values.

### iOS does not follow HTTP redirects

- **What changed:** discovery, the code exchange, refresh and registration no longer follow an HTTP redirect on iOS, as on Android. 9.x followed it and sent the call's headers, and on a 307 or 308 its request body, to the new address, which can be another host. A 3xx response now fails the call with its usual code: `service_configuration_fetch_error`, `token_exchange_failed`, `token_refresh_failed` or `registration_failed`.
- **Who is affected:** iOS apps whose provider or gateway redirects these requests.
- **What to do:** use the final URL as the `issuer` or endpoint.

### Timeout defaults

- **What changed:** an absent `connectionTimeoutSeconds` means the platform default, 15 seconds on Android and 60 on iOS (9.x could send 0, meaning no timeout). `revoke` now takes it too, with a 15-second default on both platforms (see [Revoke has a timeout](#revoke-has-a-timeout)). Android's code exchange now honours the timeout. A `connectionTimeoutSeconds` of `0`, a negative number, `NaN` or `Infinity` now rejects the call with `configuration_error` before any request; 9.x accepted them.
- **Who is affected:** apps against slow providers, and apps that pass `0` or a negative number.
- **What to do:** set `connectionTimeoutSeconds` if the defaults are too short. Pass a number greater than 0, or leave it out for the default.

### Android insecure mode allows `http://` only

- **What changed:** `dangerouslyAllowInsecureHttpRequests` allows plain `http://` URLs and nothing else. `https://` is always verified; 9.x also accepted any certificate and host name. Without the flag, an `http://` issuer rejects with `service_configuration_fetch_error`. An `http://` endpoint in `serviceConfiguration` rejects with the call's own code instead: `token_exchange_failed`, `token_refresh_failed` or `registration_failed`.
- **Who is affected:** Android apps that used the flag for self-signed or mismatched development certificates.
- **What to do:** use an Android network security config for development certificates.

### iOS enforces `dangerouslyAllowInsecureHttpRequests`

- **What changed:** on iOS, a request to a plain `http://` URL now fails before it is sent unless `dangerouslyAllowInsecureHttpRequests` is `true`, as on Android. Discovery of an `http://` issuer rejects with `service_configuration_fetch_error`; an `http://` token or registration endpoint in `serviceConfiguration` rejects with `token_exchange_failed`, `token_refresh_failed` or `registration_failed`. `error.nativeError` gives the reason. It covers discovery (also for logout), the code exchange, refresh and registration. The browser pages are checked too: see [Browser pages must use https](#browser-pages-must-use-https). 9.x ignored the flag on iOS and left `http://` to App Transport Security alone.
- **Who is affected:** iOS apps that use a plain `http://` server in development with an App Transport Security exception but without the flag.
- **What to do:** pass `dangerouslyAllowInsecureHttpRequests: true` in development only. Keep the App Transport Security exception too.

### Browser pages must use https

- **What changed:** the `authorizationEndpoint` and `endSessionEndpoint` pages, from `serviceConfiguration` or from discovery, must use `https://`. An `http://` page rejects authorize or logout with `configuration_error` before the browser opens, unless `dangerouslyAllowInsecureHttpRequests` is `true`. There is no exception for `localhost` or `127.0.0.1`. Other schemes always reject. Custom-scheme redirect URLs are not affected. 9.x opened any URL in the browser on both platforms.
- **Who is affected:** apps that sign in against a plain `http://` provider in development without the flag, for example a local test server.
- **What to do:** pass `dangerouslyAllowInsecureHttpRequests: true` to `authorize` and `logout` in development only.

### Android discovery cache

- **What changed:** an explicit `serviceConfiguration` is always used, even when a discovery document for the issuer is cached, and a document fetched by an insecure call is never served to a secure call. Endpoints passed to `prefetchConfiguration` are not remembered for its `issuer`: a later call that passes only that `issuer` runs discovery and checks `iss`, as on iOS. A discovery that sends headers (`additionalHeaders`, or `customHeaders.authorize`) neither uses nor fills the cache; 9.x cached it and served it to calls with other headers or none. iOS has no discovery cache.
- **Who is affected:** apps mixing explicit endpoints, prefetch and discovery.
- **What to do:** nothing.

### iOS checks the nonce

- **What changed:** the ID token from the code exchange is validated against the original request on iOS, so a wrong nonce rejects with `token_exchange_failed`.
- **Who is affected:** apps whose provider returns a wrong nonce.
- **What to do:** nothing for compliant providers.

### `clientAuthMethod: 'post'` works on iOS

- **What changed:** with `post`, iOS sends the client secret in the body (`client_secret_post`) for the code exchange and refresh. 9.x iOS always used Basic.
- **Who is affected:** iOS apps that set `post`.
- **What to do:** nothing if the provider expects `post`.

### Exchange parameters stay Android-only

- **What changed:** nothing; now documented. The authorize call's `additionalParameters` reach the code exchange on Android only.
- **Who is affected:** apps expecting them on iOS.
- **What to do:** nothing.

### Android browser step always settles

- **What changed:** a browser step that ends without a result rejects with `user_cancelled` when the browser had opened, otherwise with `authentication_failed` (authorize) or `end_session_failed` (logout). Some of these cases hung in 9.x. A newer sign-in or logout is never lost to a browser step that is still closing.
- **Who is affected:** Android apps.
- **What to do:** nothing.

### `androidAllowCustomBrowsers` names

- **What changed:** documented: `chrome` means Chrome as a full browser app (no tab, no warm-up); `chromeCustomTab` means a Chrome tab. The same holds for Firefox and Samsung.
- **Who is affected:** apps that listed `chrome` expecting a tab.
- **What to do:** use `chromeCustomTab`.

## Logout

### Android logout honours the browser options

- **What changed:** logout honours `androidPrefersEphemeralSession` and `androidUseAuthTab` (default `true`) and shares the one-flow slot with authorize. It has no Trusted Web Activity option. A logout that finishes after a JS reload or restart is dropped with a log warning.
- **Who is affected:** Android apps that call `logout`.
- **What to do:** pass the same `androidPrefersEphemeralSession` and `iosPrefersEphemeralSession` as to `authorize`, so the logout reaches the same browser session.

### iOS logout checks its input and response

- **What changed:** a `postLogoutRedirectUrl` that is not a URL, or a value of the wrong type, rejects with `configuration_error` instead of crashing, and a response without the request's `state` rejects with `end_session_failed`. With `iosCustomBrowser`, a response with another `state` is ignored and the logout keeps waiting. A response that carries an OAuth `error` rejects with that error as the code, as on Android; 9.x resolved the logout. As in 9.x, a missing `idToken` or `postLogoutRedirectUrl` is caught in JavaScript first; it rejects with `configuration_error` (see [Configuration errors reject](#configuration-errors-reject)).
- **Who is affected:** nobody negatively.
- **What to do:** nothing.

### `clientId` not needed for logout

- **What changed:** `EndSessionConfiguration` no longer requires `clientId`, and logout's browser options are typed. A `clientId` you still pass is accepted and not sent.
- **Who is affected:** TypeScript apps.
- **What to do:** nothing.

## Errors

### `user_cancelled` and `flow_cancelled`

- **What changed:** closing the browser rejects with `user_cancelled` on both platforms (9.x: for sign-in, `authentication_failed` on iOS and `authentication_error` on Android; for logout, `end_session_failed` on both). `cancel()` rejects the flow with `flow_cancelled`. On iOS, a failure to present the sign-in sheet is `authentication_failed` or `end_session_failed`, not a cancellation. A sheet that closes on a URL with the redirect URL's scheme but another path also rejects with `user_cancelled`; 9.x left that flow waiting with no sheet on screen.
- **Who is affected:** apps that detect cancellation by code or message.
- **What to do:** check `error.code === 'user_cancelled'`. Do not match the message: on iOS it is still AppAuth's "general error -3" text, but on Android it is now "The browser was closed", so a message check can pass on iOS and fail on Android.

### Android logout codes

- **What changed:** a logout with no browser the app allows rejects with `browser_not_found`, and one whose browser the user closes rejects with `user_cancelled`. 9.x used `end_session_failed` for both. A logout whose service configuration has no end-session endpoint rejects with `configuration_error` before a browser opens (9.x: `end_session_failed` on Android, an assertion in iOS Debug builds).
- **Who is affected:** apps that branch on logout codes.
- **What to do:** handle the two codes.

### Configuration errors reject

- **What changed:** every call reports a configuration error by rejecting with `configuration_error`; none throws synchronously. This covers the argument checks in JavaScript (9.x threw a plain `Error` without a `code` from `authorize`, `register`, `refresh` and `logout`, and rejected with one from `revoke`), a missing configuration object (9.x: a `TypeError`), and the linking error when the native module is missing (also from `cancel`, `revoke` and, on Android, `resumePendingAuthorize`). The messages are unchanged. When the discovery document has no `revocation_endpoint`, `revoke` now rejects with `service_configuration_fetch_error`.
- **Who is affected:** apps that call without `await` and wrap the call in `try`/`catch`, or that test for a synchronous throw. Apps that check `isAppAuthError`, which is now true for these errors.
- **What to do:** `await` the call inside `try`/`catch`, or use `.catch()`. Handle `configuration_error` as a bug in the configuration.

### Configuration errors up front

- **What changed:** values of the wrong type and non-string map entries reject with `configuration_error` before any network or browser step. A `serviceConfiguration` endpoint that is not an absolute URL with a scheme, a host and a port of digits only (if any) does too, for example `oauth/token`, `https://:8443/token` or `https://issuer.example:abc/token`. On iOS 16 and earlier, pass a non-ASCII host in punycode (`xn--…`). `null` entries in parameter and header maps are dropped.
- **Who is affected:** apps passing loosely typed configs.
- **What to do:** fix the value the error names.

### Invalid configurations reject on iOS too

- **What changed:** `prefetchConfiguration` and `resumePendingAuthorize` check the configuration on every platform, then resolve `false` and `null` on iOS. 9.x's `prefetchConfiguration` checked only on Android, so an invalid configuration surfaced only there.
- **Who is affected:** apps that pass an invalid configuration to these calls and test on iOS.
- **What to do:** fix the value the `configuration_error` names.

### `clientAuthMethod` is checked

- **What changed:** `clientAuthMethod` other than `'basic'` or `'post'` rejects with `configuration_error` before any request, in `authorize`, `refresh`, `prefetchConfiguration` and `resumePendingAuthorize`. 9.x sent Basic authentication for any other value, such as `'none'` or `'client_secret_post'`.
- **Who is affected:** apps that pass another value.
- **What to do:** pass `'post'` for `client_secret_post`; leave it out, or pass `'basic'`, for `client_secret_basic`.

### Provider codes pass through on iOS

- **What changed:** iOS uses the provider's `error` value as the code whatever it is; 9.x passed through only RFC 6749 codes.
- **Who is affected:** iOS apps that branch on provider errors.
- **What to do:** expect provider-specific codes on both platforms.

### New: `isAppAuthError` and typed codes

- **What changed:** `isAppAuthError` narrows a caught value, and the error-code types are exported. New codes: `configuration_error`, `authentication_in_progress`, `user_cancelled`, `flow_cancelled`; the authorization codes add `invalid_request`, `login_required`, `interaction_required`, `consent_required` and `account_selection_required`. Argument checks in JavaScript reject with `configuration_error`.
- **Who is affected:** TypeScript apps.
- **What to do:** narrow with `isAppAuthError(error)`. See [Errors](./usage/errors).

### Native error details

- **What changed:** on iOS the native `NSError` domain is `RNAppAuth`, with the original error in `userInfo.nativeError`. Android discovery errors now carry `nativeError`. On iOS, when the provider answers discovery, the token request or registration with an HTTP error, `error.nativeError` is `HTTP status <code>` instead of the response body, which can hold tokens or session data, and so is `error.message` when that body was the message (a 4xx reply whose `error` is not a string); on Android, a reply to these requests that is not JSON gives `The response is not valid JSON` instead of a message that quoted the reply. An OAuth error still gives its code and `error_description`.
- **Who is affected:** native code that inspects the error domain, and apps that read the response body from `error.nativeError`.
- **What to do:** nothing in JavaScript, unless you logged or parsed the body from `nativeError`.

### Importing without the native module

- **What changed:** importing the package without the native module (Jest, web, Expo Go) never throws. A call that needs the module then rejects with `configuration_error` and a linking message. `revoke` now needs it too: 9.x ran it in JavaScript with `fetch`. On platforms other than Android `prefetchConfiguration` resolves `false` and `resumePendingAuthorize` resolves `null`, without calling native code.
- **Who is affected:** tests and web builds, and apps that call `revoke` on the web or in Expo Go.
- **What to do:** in Jest, mock `revoke` as you mock the other calls, for example:

```ts
jest.mock('react-native-app-auth', () => ({
  ...jest.requireActual('react-native-app-auth'),
  revoke: jest.fn().mockResolvedValue(undefined),
}));
```

The `requireActual` spread also keeps `isAppAuthError` real. `isAppAuthError` is true only for an `Error` with a string `code`, so a mocked rejection needs one: `Object.assign(new Error('closed'), { code: 'user_cancelled' })`. A plain object fails the check.

## Results

### Absent values are left out

- **What changed:** a value the provider did not return is left out of the result on both platforms (9.x: `""` on iOS, `null` on Android). `idToken`, `refreshToken` and `accessTokenExpirationDate` are optional in `AuthorizeTokenResult` and `RefreshResult`, and `RefreshResult.refreshToken` is never `null`. `scopes` is always an array; the additional-parameter maps are always flat string maps (Android 9.x nested JSON, and a non-string value is now JSON text); dates use one format on both platforms.
- **Who is affected:** apps that compare result fields with `""` or `null`, or read nested maps.
- **What to do:** check fields with `!= null`. Check `idToken` and `accessTokenExpirationDate` before you use them.

### A result without a required field rejects

- **What changed:** a token response without `access_token` rejects `authorize` (and a recovered `resumePendingAuthorize`) with `token_exchange_failed`, and `refresh` with `token_refresh_failed`. So does an `access_token` that is empty or not a string, a `refresh_token` that is not a string, and an `id_token` that is null, empty or not a string; the message names the field. A `refresh_token` that is null or empty counts as absent. On Android, 9.x crashed the app on an empty token field and read JSON null as the string `"null"`. A `skipCodeExchange` result without `code` rejects with `authentication_failed`. 9.x resolved with `""` on iOS and `null` on Android. A missing, null or empty `token_type` gives `tokenType: "Bearer"` on both platforms (9.x: `""` on iOS, and Android rejected the response), and a `token_type` that is neither a string nor null, such as a number, rejects. An `expires_in` string that holds only a decimal number gives an expiry date on both platforms. The front-channel tokens of a `skipCodeExchange` result stay optional. A registration response without a non-empty string `client_id`, with `client_secret` but no `client_secret_expires_at`, or with only one of `registration_access_token` and `registration_client_uri`, rejects `register` with `registration_failed`. On Android, 9.x left that promise pending or crashed the app.
- **Who is affected:** apps whose provider omits `access_token`, which RFC 6749 requires, or sends an incomplete registration response.
- **What to do:** nothing for a provider that follows RFC 6749. Otherwise, handle the rejection, or fix the provider's response.

### Result maps are always present

- **What changed:** `additionalParameters` is required in the types of `AuthorizeCodeResult`, `RefreshResult` and `RegistrationResponse`, as `authorizeAdditionalParameters` and `tokenAdditionalParameters` are in `AuthorizeTokenResult`. Both platforms always return the map, empty when the provider sent no other parameters; 9.x typed it as optional.
- **Who is affected:** TypeScript apps and tests that build one of these results by hand, for example in a mock.
- **What to do:** add `additionalParameters: {}` to the hand-built result. Reads with `?.` still compile and can drop the `?`.

### A missing `refreshToken` after refresh means keep the old one

- **What changed:** when the provider does not issue a new refresh token, `refresh` resolves without `refreshToken`.
- **Who is affected:** apps that store `result.refreshToken` unconditionally.
- **What to do:** `const next = result.refreshToken ?? oldRefreshToken`. The same applies to `idToken`: when the result has none, keep the one from sign-in if you use it later, for example as `idTokenHint` for logout.

### Android refresh sends the client secret one way

- **What changed:** on refresh, Android sends `client_secret` in the body only for `clientAuthMethod: 'post'`. With `basic` (the default) only the Authorization header carries it; 9.x sent it in both.
- **Who is affected:** apps whose provider needs the body secret but did not set `post`.
- **What to do:** set `clientAuthMethod: 'post'`.

### Skip-exchange result on Android

- **What changed:** with `skipCodeExchange: true`, Android's `accessTokenExpirationTime` key is now `accessTokenExpirationDate`, and `state` is returned, as on iOS.
- **Who is affected:** Android apps reading front-channel tokens.
- **What to do:** read `accessTokenExpirationDate`.

### Skip-exchange result carries the nonce

- **What changed:** with `skipCodeExchange: true`, the result includes the `nonce` that was sent, on both platforms (9.x never returned it).
- **Who is affected:** apps that exchange the code on their own server.
- **What to do:** send `nonce` to the server with the code and verifier, and check it against the ID token's `nonce` claim.

### Registration dates

- **What changed:** `clientIdIssuedAt` and `clientSecretExpiresAt` are correct dates (Android 9.x produced 1970 dates). A secret that never expires leaves `clientSecretExpiresAt` out.
- **Who is affected:** apps using `register`.
- **What to do:** treat a missing `clientSecretExpiresAt` as no expiry.

## Revoke and prefetch

### Revoke's Basic header

- **What changed:** with `includeBasicAuth`, the header is base64 of the UTF-8 bytes of the form-urlencoded client ID and secret joined by `:`, as for the token endpoint. 9.x encoded the raw values, lossily outside Latin-1.
- **Who is affected:** apps whose client ID or secret has characters other than letters, digits and `* - . _`.
- **What to do:** nothing for plain credentials; otherwise check that the provider decodes Basic credentials as RFC 6749 section 2.3.1 says.

### Revoke needs a secret for Basic auth

- **What changed:** `includeBasicAuth: true` without a `clientSecret` rejects before any request. 9.x sent the string `undefined`.
- **Who is affected:** apps that set `includeBasicAuth` without a secret.
- **What to do:** pass `clientSecret`, or drop `includeBasicAuth`.

### Revoke refuses `http://` without the flag

- **What changed:** without `dangerouslyAllowInsecureHttpRequests: true`, `revoke` sends nothing to a plain `http://` issuer or revocation endpoint, on both platforms. A configured `http://` issuer or endpoint rejects with `configuration_error`; an `http://` endpoint from the discovery document rejects with `revoke_failed`. Other schemes are always refused. 9.x sent the token, and with `includeBasicAuth` the client secret, to any URL.
- **Who is affected:** apps that revoke against a plain `http://` server, usually a local test server.
- **What to do:** pass `dangerouslyAllowInsecureHttpRequests: true` in development only.

### Revoke errors and result

- **What changed:** `revoke` resolves with no value when the revocation endpoint answers 2xx. Any other status rejects with the new code `revoke_failed`, whose message names the status, and so does a request that cannot be sent (the platform's message is in `nativeError`, as for the other calls). 9.x resolved the `fetch` `Response`, also for an HTTP error, and rejected a send failure without a `code`. A discovery failure (no response, a status other than 2xx, an unreadable document, no `revocation_endpoint`) now rejects with `service_configuration_fetch_error`, as discovery does for the other calls; 9.x rejected with the original error. An issuer with a trailing slash no longer gives a `//.well-known` discovery URL.
- **Who is affected:** apps that read the `Response` of `revoke` or inspect its errors.
- **What to do:** `await revoke(...)` inside `try`/`catch`, and handle `revoke_failed`. Remove `response.ok` checks.

### Revoke has a timeout

- **What changed:** `revoke` reads `connectionTimeoutSeconds` and aborts each request (discovery and revocation) after it, default 15 seconds on both platforms. 9.x had no timeout: on Android a stalled server kept `revoke` waiting with no end, and iOS stopped after 60 seconds. A timeout rejects with `revoke_failed`, or `service_configuration_fetch_error` during discovery.
- **Who is affected:** apps that revoke against a slow server, or that pass an invalid `connectionTimeoutSeconds` in the config they also pass to `revoke` (it now rejects with `configuration_error`).
- **What to do:** set `connectionTimeoutSeconds` if 15 seconds is too short.

### Revoke follows no redirect

- **What changed:** `revoke` sends its request from the native module, like the other calls, and follows no HTTP redirect on either platform. A 3xx answer rejects with `revoke_failed`. 9.x used React Native's `fetch`, which follows redirects, so a redirect sent the token, and with `includeBasicAuth` the client credentials, to the new address.
- **Who is affected:** apps whose provider redirects the revocation URL, for example to add a trailing slash.
- **What to do:** put the final URL in `serviceConfiguration.revocationEndpoint`.

### Prefetch resolves a boolean

- **What changed:** `prefetchConfiguration` resolves `true` or `false` on Android and `false` on iOS (9.x: `undefined`, and it could hang). The warm-up binds the browser `androidAllowCustomBrowsers` selects and preloads the authorization endpoint (9.x: always Chrome, the issuer URL). An `http://` authorization endpoint is not preloaded unless `dangerouslyAllowInsecureHttpRequests` is `true`.
- **Who is affected:** apps that typed or awaited prefetch.
- **What to do:** nothing; treat the value as information.

## Android recovery

### Call `resumePendingAuthorize()` first

- **What changed:** recovery works without the `MainActivity` patch, also after a JS reload, and a result is claimed once. A new `authorize` or `logout` discards an orphaned result and logs a warning.
- **Who is affected:** Android apps that use recovery.
- **What to do:** call `resumePendingAuthorize()` at startup before any `authorize()`.

### `resumePendingAuthorize` takes `additionalHeaders`

- **What changed:** the recovered code exchange sends `additionalHeaders`, as the interrupted `authorize` would have.
- **Who is affected:** Android apps that set `additionalHeaders` for the code exchange.
- **What to do:** pass the same configuration as to `authorize`.

## TypeScript

### The config type selects the result

- **What changed:** `AuthConfiguration` resolves `AuthorizeTokenResult`, which has no `authorizationCode`. A config with `skipCodeExchange: true` is a `CodeAuthConfiguration` and resolves `AuthorizeCodeResult`. `AnyAuthConfiguration` resolves the `AuthorizeResult` union, which you narrow with `'authorizationCode' in result`. A 9.x config typed `AuthConfiguration` with `skipCodeExchange: true` no longer compiles.
- **Who is affected:** TypeScript apps that annotate a result as `AuthorizeResult` (the 9.x docs did): it is now the union, so `result.refreshToken` and `result.accessToken` no longer compile without narrowing. TypeScript apps that skip the exchange or read `authorizationCode`. This includes a config declared without a type: in `const config = { ..., skipCodeExchange: true }` TypeScript widens the flag to `boolean`, so `authorize(config)` resolves the union and `result.authorizationCode` no longer compiles.
- **What to do:** type a result from `authorize` with an `AuthConfiguration` as `AuthorizeTokenResult`, or let TypeScript infer it. Type configs that skip the exchange as `CodeAuthConfiguration`, or keep the literal with `skipCodeExchange: true as const`.

### Other type changes

- **What changed:** `prefetchConfiguration` is `Promise<boolean>` (was `Promise<void>`). `revoke` stays `Promise<void>` and now resolves no value. Its first argument has a name, `RevokeAuthConfiguration`, which also takes `connectionTimeoutSeconds`. `BuiltInParameters.prompt` also takes any string, for space-separated values such as `'login consent'`. `ResumePendingAuthorizeConfiguration` takes `additionalHeaders`. `authorizeAdditionalParameters` and `tokenAdditionalParameters` are no longer optional in `AuthorizeTokenResult`: both are always present, an empty object at least. `AppAuthError.code` is typed `ErrorCode | (string & {})`, because a provider can return any `error` string. New exports: `cancel`, `isAppAuthError`, `AuthorizeTokenResult`, `AuthorizeCodeResult`, `CodeAuthConfiguration`, `AnyAuthConfiguration`, `RevokeAuthConfiguration`, `CustomHeaders`, `AdditionalHeaders` and the error-code types. `BuiltInParameters` names `login_hint`; 9.x had the misspelt `login_prompt`.
- **Who is affected:** TypeScript apps, test mocks that build an `AuthorizeTokenResult`, and code that types `login_prompt` through `BuiltInParameters`.
- **What to do:** nothing usually; add both maps (`{}` will do) to such mocks, and rename `login_prompt` to `login_hint`.

## Known issue

:::warning[AppAuth-iOS crash on a parameter without a value]

AppAuth-iOS 3.0 and 3.1 can crash on a redirect whose query has a parameter without a value (`?flag`). This is upstream behaviour, unchanged by 10.0, and compliant providers do not send such redirects.

:::
