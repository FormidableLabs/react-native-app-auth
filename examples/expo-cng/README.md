# React Native App Auth Expo demo

An Expo SDK 58 app using Continuous Native Generation: `npx expo prebuild` writes the `ios/` and
`android/` folders, and the `react-native-app-auth` config plugin sets them up. The app signs in to
the public Duende IdentityServer demo, then refreshes, revokes and ends the session, and on Android
claims a sign-in that finished after the app was killed. It follows the device's light or dark mode.

This folder is not a Yarn workspace. It has its own Yarn version (through Corepack) and links the
library in place with `portal:`. It runs as a development build, not in Expo Go.

## Run

From the repository root (prebuild needs the compiled plugin and the types need `lib/`):

```sh
yarn build
cd examples/expo-cng
yarn install --immutable
npx expo prebuild --clean
npx expo run:ios
npx expo run:android
```

## Where things are

- `App.tsx`: the config and every call to the library.
- `src/theme.ts`, `src/ui.tsx`: the colours and the few components the screen uses. `examples/demo`
  keeps an identical copy.
- `app.json`: the plugin with its `redirectUrls` (its only option). Keep `react-native-app-auth`
  before `expo-build-properties`; the reverse order can break the iOS scene setup during prebuild.
  `ios.enableSceneSupport` is not needed for App Auth on SDK 58; it stays to show the SDK 57 setup.

## What the plugin writes

- iOS: the redirect scheme in `Info.plist`, the OAuth callback handling in the AppDelegate, and the
  `RNAppAuthAuthorizationFlowManager.h` import in the Swift bridging header.
- Android: `manifestPlaceholders.appAuthRedirectScheme` in `android/app/build.gradle`.

After `npx expo prebuild`, `ios/expocng/Info.plist` should list `io.identityserver.demo` and
`android/app/build.gradle` should set `appAuthRedirectScheme` to the same scheme. Running prebuild
again should produce the same files.

The full setup guide is in the documentation: `docs/docs/setup/expo-setup.md`.
