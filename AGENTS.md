# AGENTS.md

Guidance for contributors and coding agents working in this repository.

## What this is

`react-native-app-auth` is a React Native bridge to [AppAuth-iOS](https://github.com/openid/AppAuth-iOS) and [AppAuth-Android](https://github.com/openid/AppAuth-Android) for OAuth 2.0 and OpenID Connect: authorize (with PKCE), token refresh, revoke, end session and dynamic client registration. It also ships an Expo config plugin.

Supported floors: React Native 0.86+, iOS 15.1+, Android API 24+, Expo SDK 57+ (development builds). Node 22.13+. `expo` (`>=57`) is an optional peer dependency, used only by the config plugin.

## Repository layout

- `packages/react-native-app-auth/`: the published package.
  - `src/`: the JS API in TypeScript. `index.ts` is the public entry point, `types.ts` the public types, `requests.ts` the request objects sent to the native module. `NativeRNAppAuth.ts` is the Codegen spec of the TurboModule; the `codegenConfig` block in `package.json` (`RNAppAuthSpec`) generates the native interfaces for both platforms from it.
  - `lib/`: build output of `react-native-builder-bob`: CommonJS in `lib/commonjs`, ES modules in `lib/module`, and declarations for each under `lib/typescript`. Git-ignored; `yarn build` builds it, and `prepare` rebuilds it and `plugin/build/` before `npm pack` and `npm publish`. A root `yarn install` does not.
  - `test-fixtures/`: JSON fixtures shared by the JS and native tests.
  - `android/`: Android native module, in Kotlin under `src/main/java/com/rnappauth/`. `RNAppAuthModule.kt` extends the generated `NativeRNAppAuthSpec`; each method reads its request with `requests/RequestParser.kt` into plain Kotlin values and hands it to `core/AppAuthCore.kt`. The core and `flow/FlowCoordinator.kt` (the authorize and logout state machine) use no Android or React Native types, so they run as JVM tests; they reach AppAuth and Android through the `core/Platform.kt` interface, implemented by `AndroidPlatform.kt` with `protocol/` (AppAuth requests, HTTP connections, the revocation POST, error mapping), `browser/` (browser choice, launch, warm-up, redirect parsing, Auth Tab results) and `results/` (result maps). The library owns the browser step: `RNAppAuthActivity.kt` (not exported, `singleTask`) opens an Auth Tab or a Custom Tab and settles the flow on the redirect, the Auth Tab result or the browser closing, and the exported `RNAppAuthRedirectActivity.kt` receives the redirect for the app's `appAuthRedirectScheme` manifest placeholder and forwards it there. Both hand results to `browser/BrowserResultSink.kt`, which offers each result to `recovery/RecoveryStash.kt` first and then to the live module. The stash keeps a result that arrives after process death or a JS reload until `resumePendingAuthorize` claims it. The module registers no activity-event listener, and apps need no `MainActivity` patch; `RNAppAuthModule.stashAuthorizationResult` is kept as a no-op for 9.x patches. The library applies the `com.facebook.react` Gradle plugin, which runs Codegen into `android/build/generated/source/codegen/`; apps compile that JNI through autolinking.
  - `ios/`: iOS native module, in Swift behind a thin Objective-C++ adapter. `RNAppAuth.mm` implements the generated `NativeRNAppAuthSpec` protocol and hands each request dictionary, with plain resolve and reject blocks, to the Swift facade `AppAuthBridge/RNAppAuthCoreBridge.swift`. `Core/` holds the parser, the authorize and logout state machine (`FlowCoordinator.swift`), the call core (`AppAuthCore.swift`), the revocation POST (`Revocation.swift`), result maps and error mapping; it imports only Foundation, so it runs as a macOS `swift test` package (`native-tests/swift`, which reaches `ios/Core` through a symlink). It reaches AppAuth and UIKit through the `Core/Platform.swift` protocol, implemented by `AppAuthBridge/AppAuthPlatform.swift`: user agents, sessions per launch, a URLSession per network call, background tasks. Both folders compile into the pod's one Swift module, `react_native_app_auth`. Swift sees no Objective-C header: the presenter lookup (`RNAppAuthPresentation.m`) and the redirect router (`RNAppAuthRedirects.m`) stay in Objective-C and reach Swift as blocks. The router accepts either a forwarding AppDelegate (`RNAppAuthAuthorizationFlowManager`, bare React Native) or a registered Expo AppDelegate subscriber. The AppDelegate URL path (`resumeExternalUserAgentFlow(with:)`) resumes the live flow when AppAuth finds the URL is the flow's redirect URL (scheme, host, port and path) and its single `state` query item matches that launch's state, or it has no `state` (the flow then rejects); otherwise it returns false, settles nothing, and the app's own handler gets the URL. The public headers (`RNAppAuth.h`, `RNAppAuthAuthorizationFlowManager.h`, its delegate) are unchanged for apps. `ios/Package.swift` builds the same sources for Swift Package Manager apps (React Native 0.87 and later) as two targets, because a SwiftPM target cannot mix Swift with Objective-C: `RNAppAuthSwift` (`Core/` and `AppAuthBridge/`) and `ReactNativeAppAuth` (the Objective-C and Objective-C++ files). `RNAppAuth.mm` cannot import a Swift module, so under SwiftPM it reaches the Swift facade through `ios/SwiftPM/RNAppAuthSwiftBridge.m`; the podspec excludes the manifest and that folder. A new `.m` or `.mm` file under `ios/` must also go into the `sources` list of the `ReactNativeAppAuth` target in `ios/Package.swift`: CocoaPods picks it up by glob, and SwiftPM does not. Build a SwiftPM app after you add one.
  - `expo/ios/`, `expo-module.config.json`: the `ExpoAdapterRNAppAuth` pod, which only Expo autolinking installs. Its `ExpoAppDelegateSubscriber`, `RNAppAuthAppDelegateSubscriber`, registers with the router and passes redirect URLs and universal links to the live flow; it declares the router's C functions in its own header, `RNAppAuthExpoRedirects.h`.
  - `plugin/src/`: Expo config plugin (TypeScript, compiled to the git-ignored `plugin/build/`). On iOS it writes only the URL scheme in `Info.plist`; it does not edit `AppDelegate.swift`. `plugin/src/config-plugins.ts` loads `@expo/config-plugins` through the app's `expo`, so strict installs (pnpm) work; only its types come from the devDependency. The repository has no `expo`, so Jest maps that file to the stand-in `plugin/jest/config-plugins.ts` (`moduleNameMapper` in `package.json`).
  - `native-tests/`: the native test sources and the scripts that run them: on macOS (the Swift package, the redirect router), on a simulator or emulator, and the Expo prebuild check.
  - `src/__tests__/`, `plugin/src/__tests__/`, `plugin.fixture-coverage.spec.ts`: Jest tests.
- `examples/demo/`: bare React Native app (workspace `rnaa-demo`) that links the library from the workspace.
- `examples/expo-cng/`: Expo app using Continuous Native Generation. It is not a workspace and has its own Yarn version. It links the library in place with `portal:`.
- `docs/`: the documentation site (Docusaurus, versioned). `docs/docs/` is the next major, served at `/docs/next/`. `docs/versioned_docs/version-9.x/` is the published 9.x docs, served as the default at `/docs/`; put 9.x doc fixes there.
- `.changeset/`: pending release notes.

## Commands

Root (Yarn 1, pinned through `packageManager`):

```sh
corepack yarn@1.22.22 install --frozen-lockfile
yarn build   # builds lib/ with bob, then compiles the Expo plugin to plugin/build
yarn lint    # ESLint over the JS and TypeScript sources, Expo plugin included
yarn test    # Jest, including the plugin suites
yarn changeset
```

Inside `packages/react-native-app-auth` (or from the root with `yarn workspace react-native-app-auth <script>`):

```sh
yarn typecheck                                   # tsc --noEmit over src/, specs included
yarn test:types                                  # builds lib/, then compiles type-tests/ against it as an app would
yarn check:pack                                  # npm pack file list against test-fixtures/package-files.json
yarn build:lib                                   # lib/ only (bob build)
yarn build:plugin                                # plugin/build only; watches when run in a terminal
yarn test --watchman=false                       # if Watchman is unavailable
yarn test plugin                                 # only the Expo plugin suites
yarn test:swift                                  # iOS Swift core on macOS (swift test, no simulator)
yarn test:ios-presenter <booted-simulator-udid>  # iOS presenter selection cases
yarn test:ios-redirects                          # iOS redirect router cases on macOS (no simulator)
yarn test:android-recovery <emulator-serial>     # builds the demo, runs the Android recovery instrumentation
yarn test:expo-prebuild                          # Expo prebuild twice in examples/expo-cng; fails if the second run changes ios/ or android/
yarn test:native                                 # the native checks below in one run; --help lists checks and flags
```

`test:native` runs `test:swift`, `test:ios-redirects`, the Kotlin JVM tests and both bare demo builds, and prints PASS or FAIL for each and a summary. Device checks run only with `--ios-udid` or `--android-serial`, the prebuild check only with `--expo-prebuild`; `--only swift,kotlin` picks a subset. Logs go to the git-ignored `native-tests/logs/`.

No native script needs Metro or provider credentials. `test:expo-prebuild` needs `yarn build` at the root and `yarn install --immutable` in `examples/expo-cng` first. It deletes and regenerates that app's `ios/` and `android/` folders, Pods and Gradle output included. `test:android-recovery` builds the demo for the emulator's ABI and bakes the dev server port from `RCT_METRO_PORT` into the debug build. It runs on API 28 and later: below API 29 it skips the Chrome Auth Tab check (those images have no Chrome), and below API 33 the saved-state case (it recreates the activity through per-app locales).

The Kotlin unit tests (JVM, no device) run through the demo's Gradle project:

```sh
cd examples/demo/android && ./gradlew :react-native-app-auth:test
```

The library is compiled through the `node_modules/react-native-app-auth` symlink, and Kotlin's incremental compilation can then report bogus `internal` or unresolved-reference errors. Delete `packages/react-native-app-auth/android/build/kotlin` and run again. The test task declares `test-fixtures/` and `android/src/main/java` as inputs, so a fixture-only change re-runs it; add `--rerun` to run the tests when nothing changed. To repeat a failing random flow sequence, pass the seed it prints: `./gradlew :react-native-app-auth:testDebugUnitTest -Prnappauth.flowSeed=<seed>`.

Codegen runs on `pod install` (iOS) and on every Gradle build (Android). The demo's Android build caches its autolinking configuration in `examples/demo/android/build/generated/autolinking/` and refreshes it only when the app's `package.json` or lockfile changes. After changing `codegenConfig`, delete that folder, or the app builds without the library's JNI and the module is missing at runtime.

Typecheck the examples with `./node_modules/.bin/tsc --noEmit` inside `examples/demo` or `examples/expo-cng`, after `yarn build`: they compile against the declarations in `lib/`.

Bare demo (`examples/demo`):

```sh
cd examples/demo/ios && pod install
xcodebuild -workspace Example.xcworkspace -scheme Example -configuration Debug \
  -destination 'platform=iOS Simulator,name=<simulator>' build
cd ../android && ./gradlew :app:assembleDebug
```

Expo example (`examples/expo-cng`, Yarn 4 through Corepack):

```sh
cd examples/expo-cng
yarn install --immutable             # links the library; re-run only when its dependencies change
npx expo prebuild --clean --no-install
cd ios && pod install && cd ..
xcodebuild -workspace ios/expocng.xcworkspace -scheme expocng -configuration Debug \
  -destination 'platform=iOS Simulator,name=<simulator>' build
cd android && ./gradlew :app:assembleDebug
```

The `portal:` link points at `packages/react-native-app-auth`, so the Expo app sees library edits without reinstalling, and its lockfile entry does not change with library content. Run `yarn build` at the root first: prebuild needs `plugin/build/` and the types need `lib/`. `metro.config.js` adds the library folder to Metro's watch list and resolves the library's imports from the app's `node_modules`, not the library's own.

The package's `exports` map sends installed apps to the built code: Metro resolves `import` (`lib/module`), Jest resolves `require` (`lib/commonjs`), and a resolver with neither falls back to `default` (`lib/commonjs`). Its first key, `source`, points at `src/index.ts`; both example apps add `source` to Metro's `unstable_conditionNames` in their `metro.config.js`, so they bundle the TypeScript source and pick up library edits without `yarn build`. Apps that install the package never set it.

To check that the module works without React Native's legacy module interop: on iOS (React Native 0.88+), run `RCT_USE_PREBUILT_RNCORE=0 RCT_REMOVE_LEGACY_MODULE_INTEROP=1 pod install`, which adds the define to every pod target, then build. On 0.87, run `RCT_USE_PREBUILT_RNCORE=0 pod install` with a Podfile `post_install` that adds `RCT_REMOVE_LEGACY_MODULE_INTEROP=1` to every pod target's `GCC_PREPROCESSOR_DEFINITIONS` instead. Either way the source build is needed: the prebuilt React Native core ignores the define. On Android, which has no compile-time switch in the prebuilt React Native, override `useTurboModuleInterop()` to return `false` with `ReactNativeFeatureFlags.dangerouslyForceOverride` after `loadReactNative(this)` in `MainApplication`.

Metro's default port may already be in use on your machine. Pass `--port <port>` to `react-native start` / `expo start` and the same port to `run-ios`, `run-android`, `expo run:ios` or `expo run:android`.

## Verifying a change

1. Static: `yarn lint`, `yarn typecheck`, `yarn test:types`, `yarn build` and `yarn check:pack` in the package, `git diff --check`. If the published files change on purpose, run `yarn check:pack --update` and review the snapshot diff.
2. Unit: `yarn test`.
3. Native: any change under `android/`, `ios/` or `plugin/` needs a native build. Build the bare demo for both platforms, run `./gradlew :react-native-app-auth:test` for changes under `android/`, and run `yarn test:swift` and `yarn test:ios-redirects` for changes under `ios/`. For plugin changes, also run `yarn test:expo-prebuild` (the two prebuilds must give identical output) and build the Expo example for both platforms. Run `test:ios-presenter` and `test:android-recovery` when you touch presentation or recovery code. `yarn test:native` runs the macOS, JVM and build checks in one go; add the device and prebuild flags as the change needs.

CI runs install, build, lint, typecheck, the type tests, the pack check and Jest, and in separate jobs the Kotlin JVM tests and the Swift core and redirect router tests (`test:swift`, `test:ios-redirects`). It builds no app and runs nothing on a device, simulator or real sign-in. Green CI is not evidence that the library compiles into an app or that an auth flow works, so say exactly which native checks you ran.

## Conventions

- Add a changeset (`yarn changeset`) for every change to the published package.
- Conventional commit messages: `fix:`, `feat:`, `docs:`, `test:`, `chore:`, `ci:`, with an optional scope such as `fix(ios):`.
- Do not commit build output (`plugin/build/`, `android/build/`, `ios/build/`, `Pods/`, or the generated `ios/` and `android/` folders in `examples/expo-cng`).
- Never bypass hooks with `--no-verify`.
- Keep Android and iOS behaviour in step. A behaviour change on one platform needs the matching change, or an explicit note, on the other.

## Where behaviour is specified

Read the tests before changing behaviour. Paths are relative to `packages/react-native-app-auth/` unless they start with `examples/`.

- JS API, argument validation and the request each call sends to the TurboModule: `src/__tests__/index.spec.ts`
- Request object for each call, the spec method that receives it and the platforms that call native code: `test-fixtures/request-matrix.json`, run by `src/__tests__/request-matrix.spec.ts`.
- Importing without the native module, and the linking error a call then raises: `src/__tests__/unlinked-native-module.spec.ts`.
- Revoke's checks in JS and the request it sends to native: `src/__tests__/revoke.spec.ts`. The revocation POST (no redirect followed, the http rule, the timeout, the form body and Basic header vectors): `android/src/test/java/com/rnappauth/protocol/RevocationTest.kt` and `native-tests/swift/Tests/RNAppAuthCoreTests/RevocationTests.swift`; endpoint choice and discovery: the revoke cases in `AppAuthCoreTest.kt` and `AppAuthCoreTests.swift`. Native error mapping: `src/__tests__/native-auth-errors.spec.ts`. `isAppAuthError` and the typed error codes: `src/__tests__/errors.spec.ts`. Android process-death recovery API: `src/__tests__/resume-pending-authorize.spec.ts`. Prefetch result: `src/__tests__/prefetch-configuration.spec.ts`. The typed error codes, the platform defaults the docs state and the resume and prefetch values JS answers on its own, against the fixtures: `src/__tests__/fixture-contracts.spec.ts`.
- Result keys, absent values and error codes per platform: `test-fixtures/result-shapes.json`. Its `errors.codes` rows carry a `platforms` list, which the JS, Kotlin and Swift code checks read. Event sequences for the authorize and logout flows: `test-fixtures/flow-sequences.json`. Default values each native parser uses when a request leaves them out (the connection timeout): `test-fixtures/request-defaults.json`. How both platforms read `token_type`, `expires_in` and the token fields in a token reply, and which replies reject: `test-fixtures/token-replies.json`, read by `android/src/test/java/com/rnappauth/protocol/TokenRepliesTest.kt` (the reply body Android rewrites before AppAuth parses it) and `TokenRepliesTests.swift` (the fields iOS reads after AppAuth parsed it). Which registration replies reject with `registration_failed`: `test-fixtures/registration-replies.json`, read by `android/src/test/java/com/rnappauth/protocol/RegistrationRepliesTest.kt` (checked before AppAuth parses the reply) and `RegistrationRepliesTests.swift` (the rows AppAuth-iOS does not reject itself). Which explicit `serviceConfiguration` endpoint strings both platforms accept (absolute, with a scheme and a host): `test-fixtures/endpoint-urls.json`, read through `refresh` and `authorize` by `AppAuthCoreTest.kt` and `AppAuthCoreTests.swift`.
- Wrong-typed or missing request values, and whether JS throws or sends them and each native parser accepts or rejects them: `test-fixtures/request-rejections.json`. Each row patches a `request-matrix.json` case. Readers: `src/__tests__/request-rejections.spec.ts`, `android/src/test/java/com/rnappauth/requests/RequestRejectionsTest.kt` and `RequestParserTests.swift`.
- Public types as an app sees them, including the `authorize` overloads: `type-tests/consumer.ts`.
- How Android reads each request (defaults, timeouts, null versus absent), checked against every request in `request-matrix.json`: `android/src/test/java/com/rnappauth/requests/`
- Flow states, events and invariants: every sequence in `flow-sequences.json` and a seeded random run, against the coordinator and through the module core: `android/src/test/java/com/rnappauth/flow/`. The random run checks I1–I8 after each event and compares every observable with the reference model `FlowModel.kt`, which must also predict every fixture row. It prints how often it reached each state, event and situation, and fails when one falls under its floor. Per-call isolation, discovery cache, prefetch, `cancel()` and `iss`: `android/src/test/java/com/rnappauth/core/AppAuthCoreTest.kt`. Process-death recovery and the sink's stash-first order: `android/src/test/java/com/rnappauth/recovery/RecoveryTest.kt`. Browser choice, the launch for each path, Auth Tab result codes, the per-launch Auth Tab result keys and the redirect-receiver checks: `android/src/test/java/com/rnappauth/browser/`.
- Android result maps against the 10.0 column of `result-shapes.json`, keys and value types: `android/src/test/java/com/rnappauth/results/`. The resume, prefetch and revoke values: `android/src/test/java/com/rnappauth/core/ResultShapeRowsTest.kt`. Android error codes against the fixture rows for Android, and no code written inline in the main sources: `android/src/test/java/com/rnappauth/ErrorCodesTest.kt`. Connections, insecure mode and parameters: `android/src/test/java/com/rnappauth/protocol/`. Packages that must stay free of Android and React Native imports: `android/src/test/java/com/rnappauth/ArchitectureTest.kt`.
- Expo plugin transforms: `plugin/src/__tests__/` and `plugin.fixture-coverage.spec.ts`. Same output when the plugin runs on its own output: `native-tests/expo-prebuild-twice.sh`.
- iOS (Swift, `native-tests/swift/Tests/RNAppAuthCoreTests/`): every iOS sequence in `flow-sequences.json` and a seeded random run, against the coordinator and through the core, with the Android-only rows skipped by their `platforms` key, checked against the reference model `FlowModel.swift` as on Android: `FlowSequencesTests.swift`. Per-call isolation (connection options, issuer policy), deliveries addressed to their launch, presentation failure versus dismissal, `cancel()`, `invalidate`, overlap and configuration errors: `AppAuthCoreTests.swift`. How iOS reads each request, with the defaults and rejection rows: `RequestParserTests.swift`. Result maps against the 10.0 column of `result-shapes.json`, the resume and revoke values, AppAuth error mapping and no code written inline under `ios/`: `ResultMapsTests.swift`.
- iOS presenter selection: `native-tests/ios-presentation.m`
- Android browser step and recovery on a device (the merged manifest's redirect receiver, the redirect through `RNAppAuthRedirectActivity`, `cancel()`, a JS reload, recreation from saved state, Auth Tab result codes and an Auth Tab redirect to another path through the real launcher, recovered results and token requests (token replies without `token_type` included, and malformed token fields and error statuses without an OAuth error through the live exchange, the resumed exchange and refresh), a malformed registration reply that settles `register` once, `claims` in the authorization request, the Custom Tab on the warm-up's session, no session from a released or replaced warm-up, and the `stashAuthorizationResult` no-op): `examples/demo/android/app/src/androidTest/java/com/example/RNAppAuthRecoveryInstrumentation.java`
