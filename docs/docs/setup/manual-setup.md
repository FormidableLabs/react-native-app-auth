---
sidebar_position: 2
slug: /usage/manual-setup
---

# Manual Setup

:::info[Upgrading from 9.x?]

Read the [migration guide](../migrating-to-v10) too.

:::

This page sets up the iOS and Android projects by hand, for React Native apps without Expo. Using Expo? Follow [Expo setup](./expo-setup) instead.

## iOS Setup

Three steps:

1. [Install native dependencies](#install-native-dependencies)
2. [Register redirect URL scheme](#register-redirect-url-scheme)
3. [Forward redirect URLs to the library](#define-openurl-callback-in-appdelegate) (only for custom browsers and universal links)

### Install native dependencies

This library depends on the native [AppAuth-iOS](https://github.com/openid/AppAuth-iOS) project, version `~> 3.0`. Install the library with CocoaPods or Swift Package Manager. Carthage and hand-linked static libraries are not supported.

#### CocoaPods

CocoaPods installs AppAuth-iOS 3.0.0 with the library:

```sh
cd ios
pod install
```

3.0.0 is the last AppAuth-iOS release on CocoaPods. `pod install` prints `[!] AppAuth has been deprecated`; the pod still installs and builds, and no action is needed. If another pod in your app pins AppAuth below 3.0, the install does not resolve.

#### Swift Package Manager

React Native 0.87 and later can build an app with Swift Package Manager (SwiftPM) instead of CocoaPods. The library ships `ios/Package.swift`, which React Native's SwiftPM autolinking uses as is. SwiftPM fetches AppAuth-iOS from GitHub, from 3.0.0 up to, but not including, 4.0.0, so it resolves the latest 3.x release.

Set up SwiftPM with React Native's `spm` command, in the app folder:

```sh
npx react-native spm add --deintegrate
```

`--deintegrate` moves a CocoaPods app to SwiftPM. After you add or upgrade a native library, run `npx react-native spm update`. React Native's SwiftPM guide for your version has the details.

The library's package needs React Native's local binaries, which `react-native spm add` uses by default. React Native's remote package mode (`RN_SPM_REMOTE_URL` and `RN_SPM_REMOTE_VERSION`) is not supported.

Another Swift package in the app that depends on AppAuth-iOS shares the same copy. A copy that reaches the app another way, for example a framework you add by hand, is a second copy of AppAuth's classes in one app. Keep one source of AppAuth-iOS.

The rest of the setup is the same for both. To use the library's Objective-C protocol from Swift, `import ReactNativeAppAuth` in `AppDelegate.swift`; a bridging header also works ([step 1](#1-adopt-the-protocol-in-the-appdelegate)).

In an Expo app, the library installs through CocoaPods, as [Expo setup](./expo-setup) describes.

### Register redirect URL scheme

Add your redirect URL scheme to `Info.plist`, so iOS routes the redirect to your app:

```xml
<key>CFBundleURLTypes</key>
<array>
  <dict>
    <key>CFBundleURLName</key>
    <string>com.your.app.identifier</string>
    <key>CFBundleURLSchemes</key>
    <array>
      <string>io.identityserver.demo</string>
    </array>
  </dict>
</array>
```

- `CFBundleURLName` is any globally unique string. A common practice is to use your app identifier.
- `CFBundleURLSchemes` is an array of URL schemes your app needs to handle. The scheme is the
  beginning of your OAuth redirect URL, up to the scheme separator (`:`) character. For example, if your redirect URL
  is `com.myapp://oauth`, the URL scheme is `com.myapp`.

### Forward redirect URLs to the library {#define-openurl-callback-in-appdelegate}

With the default browser (`ASWebAuthenticationSession`), the redirect goes straight back to the library and your app's URL handlers never see it. Forwarding URLs is needed when the redirect opens your app like any other link:

- `iosCustomBrowser` (Safari, Chrome, Firefox or Opera). If the AppDelegate does not adopt the protocol (step 1), such a call rejects with `configuration_error`. If it does, but a scene app does not forward URLs (step 2a), the redirect never reaches the library. With a custom-scheme redirect, the call then rejects with `user_cancelled` when the app becomes active again, even after a completed sign-in in the browser. With an `https` redirect, it waits until [`cancel()`](./authorization#cancelling-a-flow).
- a universal-link redirect, or a provider app that hands the sign-in back to your app through a link while a flow is waiting.

In an Expo app with the config plugin, skip this section. The library's Expo AppDelegate subscriber forwards the URLs ([Expo setup](./expo-setup)).

:::tip[Skip this step if you use neither]

Adding it does no harm.

:::

#### 1. Adopt the protocol in the AppDelegate

The protocol is declared in Objective-C. With Swift Package Manager, make it visible in `AppDelegate.swift` with an import, and skip the bridging header (items 1 and 2):

```swift
import ReactNativeAppAuth
```

With CocoaPods, a Swift app needs a bridging header (it also works with Swift Package Manager):

1. Create a header file in your project, for example `AppDelegate+RNAppAuth.h`, containing:

   ```objc
   #import "RNAppAuthAuthorizationFlowManager.h"
   ```

2. In Xcode's Build Settings, set **Objective-C Bridging Header** to that file, for example `$(SRCROOT)/AppDelegate+RNAppAuth.h`.

3. Adopt `RNAppAuthAuthorizationFlowManager` in `AppDelegate.swift`:

   ```swift
   @main
   class AppDelegate: UIResponder, UIApplicationDelegate,
     RNAppAuthAuthorizationFlowManager
   {
     // Required by the RNAppAuthAuthorizationFlowManager protocol. The library sets it when a flow starts.
     public weak var authorizationFlowManagerDelegate:
       RNAppAuthAuthorizationFlowManagerDelegate?

     // ... existing code ...
   }
   ```

Then offer each incoming URL to `authorizationFlowManagerDelegate`. Where that happens depends on whether your app uses scenes.

#### 2a. Scene apps (the React Native 0.88 template) {#scene-apps}

In an app with a `SceneDelegate`, UIKit delivers URLs to the scene and does not call the AppDelegate's `application(_:open:options:)` or `application(_:continue:restorationHandler:)`, so `RCTLinkingManager` calls placed there never run. Offer each URL and each web user activity to the library in `SceneDelegate.swift`, and pass the ones it declines to `RCTLinkingManager`'s scene methods:

```swift
// Each URL goes to react-native-app-auth first. Linking gets the rest.
func scene(_ scene: UIScene, openURLContexts URLContexts: Set<UIOpenURLContext>) {
  let appAuth = (UIApplication.shared.delegate as? AppDelegate)?.authorizationFlowManagerDelegate
  let remaining = URLContexts.filter { appAuth?.resumeExternalUserAgentFlow(with: $0.url) != true }
  if !remaining.isEmpty {
    RCTLinkingManager.scene(scene, openURLContexts: remaining)
  }
}

func scene(_ scene: UIScene, continue userActivity: NSUserActivity) {
  let appAuth = (UIApplication.shared.delegate as? AppDelegate)?.authorizationFlowManagerDelegate
  if userActivity.activityType == NSUserActivityTypeBrowsingWeb,
    appAuth?.resumeExternalUserAgentFlow(with: userActivity.webpageURL) == true
  {
    return
  }
  RCTLinkingManager.scene(scene, continue: userActivity)
}
```

Notes:

- `RCTLinkingManager.scene(_:openURLContexts:)` and `RCTLinkingManager.scene(_:continue:)` exist from React Native 0.88. On 0.86 and 0.87, pass the declined URLs to the AppDelegate methods instead:

  ```swift
  // in scene(_:openURLContexts:)
  for context in remaining {
    _ = RCTLinkingManager.application(UIApplication.shared, open: context.url, options: [:])
  }
  // in scene(_:continue:)
  _ = RCTLinkingManager.application(UIApplication.shared, continue: userActivity, restorationHandler: { _ in })
  ```

- `RCTLinkingManager.scene(_:openURLContexts:)` passes only the first URL of the set to `Linking`.
- URLs that open the app at cold start arrive in `scene(_:willConnectTo:options:)` as `connectionOptions.urlContexts`. When the scene starts a new React Native instance, as the template does, no flow can be waiting for them: a flow does not survive its React Native instance. If your app keeps one React Native instance across scene connections, offer `connectionOptions.urlContexts` to `resumeExternalUserAgentFlow(with:)` first, as `scene(_:openURLContexts:)` does.
- Moving an app to the scene template: move the URL handling from the AppDelegate to the `SceneDelegate` as shown. The AppDelegate keeps the protocol and the property.

#### 2b. Apps without scenes {#apps-without-scenes}

Offer the URL in the AppDelegate, then fall back to React Native's `Linking`:

```swift
func application(
  _ app: UIApplication,
  open url: URL,
  options: [UIApplication.OpenURLOptionsKey: Any] = [:]
) -> Bool {
  if authorizationFlowManagerDelegate?.resumeExternalUserAgentFlow(with: url) == true {
    return true
  }
  return RCTLinkingManager.application(app, open: url, options: options)
}

func application(
  _ application: UIApplication,
  continue userActivity: NSUserActivity,
  restorationHandler: @escaping ([UIUserActivityRestoring]?) -> Void
) -> Bool {
  if userActivity.activityType == NSUserActivityTypeBrowsingWeb,
    authorizationFlowManagerDelegate?.resumeExternalUserAgentFlow(with: userActivity.webpageURL) == true
  {
    return true
  }
  return RCTLinkingManager.application(
    application,
    continue: userActivity,
    restorationHandler: restorationHandler
  )
}
```

#### Which URLs the library takes

`resumeExternalUserAgentFlow(with:)` returns `true` for the redirect of the flow that is waiting: the URL goes to that flow's redirect URL (scheme, host, port and path; not the query) and carries exactly one `state` query parameter, equal to that flow's state. The query is read as form-urlencoded, so `+` is a space. It also returns `true` for the flow's redirect URL with no `state`, and the flow rejects with the provider's `error` or a state mismatch. For any other URL, or when no flow is waiting, it returns `false` and changes nothing, so pass the URL on to your own handling. A redirect with another `state` does not end the flow; it keeps waiting.

The default sign-in sheet does not go through the AppDelegate. It closes on any URL with the redirect URL's scheme. If that URL is not the flow's redirect URL (for example another path), the flow rejects with `user_cancelled`, as when the user closes the sheet.

:::warning[Your own `state`]

If you pass your own `state` in `additionalParameters`, the library uses it to tell sign-ins apart, so it must be different, unguessable and URL-safe every time. A redirect carrying an older `state` is ignored.

:::

### Custom browsers

`iosCustomBrowser: 'chrome'`, `'firefox'` or `'opera'` needs the browser's scheme in `LSApplicationQueriesSchemes` in `Info.plist`. Safari needs nothing.

```xml
<key>LSApplicationQueriesSchemes</key>
<array>
  <string>googlechromes</string>
  <string>firefox</string>
  <string>opera-https</string>
</array>
```

If the browser is not installed, or its scheme is missing from the list, the call rejects with `browser_not_found`. The library does not fall back to the App Store.

While the other browser is in front, your app (and its JavaScript) is suspended. iOS does not tell the library that the user left the browser without finishing, so the library watches the app instead. In a scene app (the React Native 0.88 and Expo templates), when the user comes back to your app and no redirect arrives with that return, the call rejects with `user_cancelled`. A redirect that arrives later is ignored. This applies only when the redirect URL has a custom scheme: a universal-link (`https`) redirect can reach the app after it becomes active, so that flow waits until a redirect arrives or you call [`cancel()`](./authorization#cancelling-a-flow). An app without scenes also waits. In those cases, offer a way to cancel when the user comes back.

### Limits

- One authorize or logout runs at a time per app. A second one rejects with `authentication_in_progress`.
- The protocol has a single `authorizationFlowManagerDelegate`, so several React Native hosts in one app cannot each use `iosCustomBrowser`.
- On iPad with several windows, the sign-in sheet is presented on the AppDelegate's window when it is in the foreground, otherwise on the only foreground scene. With several foreground scenes and no such window, the library cannot tell which one started the flow, and authorize rejects with `authentication_failed`. Start sign-in from the active window.
- A JS reload closes an open sign-in sheet; the flow it belonged to is gone with the old JavaScript.
- iOS has no process-death recovery: `resumePendingAuthorize()` always resolves `null`.

### Mac Catalyst

Mac Catalyst builds need a deployment target of 15.2 or later. Custom browsers are not available on Mac Catalyst: `iosCustomBrowser` is ignored there, and the sign-in opens in the default browser sheet. The `user_cancelled` rule for custom browsers (above) does not apply.

:::warning[Test sign-in on Mac Catalyst yourself]

Catalyst builds are compiled in testing but not run.

:::

## Android Setup

The library opens the browser from its own activity and receives the redirect in its own exported `com.rnappauth.RNAppAuthRedirectActivity`. Your `MainActivity` needs no changes.

### Redirect scheme

Set the redirect scheme as a manifest placeholder in the `defaultConfig` of `android/app/build.gradle`:

```groovy
android {
  defaultConfig {
    manifestPlaceholders = [
      appAuthRedirectScheme: 'io.identityserver.demo'
    ]
  }
}
```

The scheme is the beginning of your OAuth redirect URL, up to the scheme separator (`:`) character. For example, if your redirect URL
is `com.myapp://oauth`, the URL scheme is `com.myapp`. The scheme must be in lowercase.

:::warning[No default scheme]

The library has no default for this placeholder. If you neither set it nor re-declare the redirect activity (below), the manifest merge fails with a missing `appAuthRedirectScheme` placeholder.

:::

If your app also uses [React Navigation deep linking](https://reactnavigation.org/docs/deep-linking/#set-up-with-bare-react-native-projects), make this scheme (and the scheme in the config's `redirectUrl`) different from the scheme in your deep-linking intent filter. For example, if the scheme in your intent filter is `com.myapp`, use `com.myapp.auth` for the redirect, [as seen here](https://github.com/FormidableLabs/react-native-app-auth/issues/494#issuecomment-797394994).

:::note[Use a scheme no other app uses]

If another app on the device registers the same redirect scheme, Android can show a chooser when the redirect comes back, and the user may pick the wrong app. Use a scheme only your app registers, such as your application ID (`com.mycompany.myapp`), or an [https App Links redirect](#several-schemes-or-an-https-app-links-redirect).

:::

### Several schemes, or an https (App Links) redirect

Re-declare the library's redirect activity in your `AndroidManifest.xml` with `tools:node="replace"` and one intent filter per redirect. It replaces the library's declaration, so the `appAuthRedirectScheme` placeholder is then not used.

```xml
<manifest xmlns:android="http://schemas.android.com/apk/res/android"
          xmlns:tools="http://schemas.android.com/tools">
  <application>
    <activity
      android:name="com.rnappauth.RNAppAuthRedirectActivity"
      android:exported="true"
      android:theme="@android:style/Theme.Translucent.NoTitleBar"
      tools:node="replace">
      <intent-filter>
        <action android:name="android.intent.action.VIEW"/>
        <category android:name="android.intent.category.DEFAULT"/>
        <category android:name="android.intent.category.BROWSABLE"/>
        <data android:scheme="com.myapp.auth"/>
      </intent-filter>
      <intent-filter android:autoVerify="true">
        <action android:name="android.intent.action.VIEW"/>
        <category android:name="android.intent.category.DEFAULT"/>
        <category android:name="android.intent.category.BROWSABLE"/>
        <data android:scheme="https" android:host="example.domain"/>
      </intent-filter>
    </activity>
  </application>
</manifest>
```

Replace `android:host` with the domain of your redirect URL.

Before it opens a browser, authorize and logout check that an activity in your app receives the redirect URL:

- If none does, the call rejects with `configuration_error`, naming the placeholder and the activity.
- If AppAuth's own `net.openid.appauth.RedirectUriReceiverActivity` receives it (an older setup), the call rejects with `configuration_error` even when the library's activity also does. Rename it to `com.rnappauth.RNAppAuthRedirectActivity` and keep the intent filters.

### Browser: Auth Tab and Custom Tabs

By default, sign-in and logout open in an [Auth Tab](https://developer.chrome.com/docs/android/custom-tabs/guide-auth-tab) when the browser supports it (Chrome 137 or later), and in a Custom Tab otherwise. See the [Android browser options](./config#android-browser-options) to choose the browser.

:::tip[Test the Custom Tabs path]

On a device whose Chrome supports the Auth Tab, a debug build of your app reads this switch. Release builds ignore it.

```sh
adb shell settings put global rnappauth_force_custom_tabs 1
```

Set it back to `0` when you are done.

:::
