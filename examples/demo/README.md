# React Native App Auth demo

![Demo](demo.gif)

A bare React Native 0.88 app that signs in to the public Duende IdentityServer demo or an Auth0
tenant, then refreshes, revokes and ends the session. It follows the device's light or dark mode.

The demo is a Yarn workspace that links the library from `packages/react-native-app-auth`. Needs
Node 22.13+, iOS 15.1+ and Android API 24+.

## Run

From the repository root:

```sh
corepack yarn@1.22.22 install --frozen-lockfile
cd examples/demo
(cd ios && pod install)
npx react-native run-ios
npx react-native run-android
```

Start Metro yourself with `yarn start`. To use another port, pass the same `--port <port>` to Metro
and to the run command.

## Where things are

- `App.tsx`: the provider configs and every call to the library.
- `src/theme.ts`, `src/ui.tsx`: the colours and the few components the screen uses. `examples/expo-cng`
  keeps an identical copy.
- `android/app/src/main/AndroidManifest.xml`: the demo has two redirect schemes, one per provider,
  so it re-declares the library's redirect activity with one intent filter per scheme. An app with
  one scheme sets `manifestPlaceholders.appAuthRedirectScheme` in `android/app/build.gradle` instead.
- `ios/Example/Info.plist`: the same two schemes under `CFBundleURLTypes`.

## Native test suites

From the repository root, against a booted simulator or emulator. Neither needs Metro or provider
credentials:

```sh
yarn workspace react-native-app-auth test:ios-presenter <simulator-udid>
yarn workspace react-native-app-auth test:android-recovery <emulator-serial>
```
