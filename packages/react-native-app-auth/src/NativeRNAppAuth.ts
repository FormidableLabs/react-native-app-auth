/**
 * Codegen TurboModule spec for react-native-app-auth 10.0.
 *
 * Contract rules:
 * - Every input is `Object`. The JS adapter (`src/index.ts`) builds the request from the public
 *   types in `./types.ts` and the request shapes in `./requests.ts`; each native side parses and
 *   validates it (Kotlin `RequestParser`, Swift `RequestParser`). Codegen generates typed C++
 *   structs for object parameters on iOS only, and Android gets a `ReadableMap` regardless, so
 *   typed inputs would buy a conversion layer and nothing else.
 * - Results are typed. Codegen returns object results as plain dictionaries on both platforms,
 *   so typed results cost nothing natively and document the boundary.
 * - Method names: `registerClient`, not `register` (a C++ keyword). The public JS API keeps `register`.
 * - Timeouts cross the boundary in seconds. Android converts to milliseconds itself.
 * - Both platforms accept every key; each ignores the other platform's keys.
 *
 * Codegen only reads files named `Native*.ts` under `jsSrcsDir`, so `requests.ts` and `types.ts`
 * are invisible to it by design.
 *
 * Codegen accepts `Promise<NativeAuthorizeResult | null>` (checked with React Native 0.87.1 on
 * both platforms): native code resolves `null` when there is nothing to claim.
 */
import type { TurboModule } from 'react-native';
import { TurboModuleRegistry } from 'react-native';

export type NativeStringMap = Object;

/** Result of `authorize` and `resumePendingAuthorize`. See `test-fixtures/result-shapes.json` for
 *  which keys are present in the full-exchange and the skipCodeExchange cases. */
export type NativeAuthorizeResult = {
  accessToken?: string;
  accessTokenExpirationDate?: string;
  idToken?: string;
  refreshToken?: string;
  tokenType?: string;
  scopes: Array<string>;
  authorizeAdditionalParameters?: NativeStringMap;
  tokenAdditionalParameters?: NativeStringMap;
  additionalParameters?: NativeStringMap;
  authorizationCode?: string;
  state?: string;
  codeVerifier?: string;
  nonce?: string;
};

export type NativeRefreshResult = {
  accessToken?: string;
  accessTokenExpirationDate?: string;
  additionalParameters?: NativeStringMap;
  idToken?: string;
  refreshToken?: string;
  tokenType?: string;
};

export type NativeRegistrationResult = {
  clientId: string;
  additionalParameters?: NativeStringMap;
  clientIdIssuedAt?: string;
  clientSecret?: string;
  clientSecretExpiresAt?: string;
  registrationAccessToken?: string;
  registrationClientUri?: string;
  tokenEndpointAuthMethod?: string;
};

export type NativeEndSessionResult = {
  state?: string;
  idTokenHint?: string;
  postLogoutRedirectUri?: string;
};

export interface Spec extends TurboModule {
  /** Resolves true when discovery for the issuer is cached afterwards. iOS resolves false. */
  prefetchConfiguration(request: Object): Promise<boolean>;
  registerClient(request: Object): Promise<NativeRegistrationResult>;
  authorize(request: Object): Promise<NativeAuthorizeResult>;
  /** Claims an orphaned authorization result once (I7). iOS resolves null. */
  resumePendingAuthorize(request: Object): Promise<NativeAuthorizeResult | null>;
  refresh(request: Object): Promise<NativeRefreshResult>;
  logout(request: Object): Promise<NativeEndSessionResult>;
  /** RFC 7009 token revocation. Resolves with no value; the request follows no redirect. */
  revoke(request: Object): Promise<void>;
  /**
   * Cancels the interactive flow in flight, authorize or logout. Resolves true when a flow was in
   * flight and is now cancelled; false when nothing was in flight or the flow was already exchanging.
   * The public `cancel()` calls it.
   */
  cancel(): Promise<boolean>;
}

// `get`, not `getEnforcing`: importing the package must not throw when the native module is
// missing. `index.ts` raises the linking error when a call is made. react-native-web has no
// `TurboModuleRegistry`. Codegen needs the plain `TurboModuleRegistry.get<Spec>()` call, so the
// guard is a condition, not optional chaining.
export default TurboModuleRegistry ? TurboModuleRegistry.get<Spec>('RNAppAuth') : null;
