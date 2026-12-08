/**
 * Compile-only checks of the published declarations, imported by package name the way an app
 * imports them. `yarn test:types` builds lib/ and runs tsc over this file under several app-like
 * configurations. Every `@ts-expect-error` line must fail to compile, or tsc reports it.
 */
import {
  DEFAULT_TIMEOUT_ANDROID,
  DEFAULT_TIMEOUT_IOS,
  SECOND_IN_MS,
  authorize,
  cancel,
  isAppAuthError,
  logout,
  prefetchConfiguration,
  refresh,
  register,
  resumePendingAuthorize,
  revoke,
} from 'react-native-app-auth';
import type {
  AdditionalHeaders,
  AndroidBrowser,
  AnyAuthConfiguration,
  AppAuthError,
  AppAuthErrorCode,
  AuthConfiguration,
  AuthOptions,
  AuthorizeCodeResult,
  AuthorizeResult,
  AuthorizeTokenResult,
  BaseAuthConfiguration,
  BaseConfiguration,
  BuiltInParameters,
  BuiltInRegistrationParameters,
  ClientAuthMethod,
  CodeAuthConfiguration,
  CustomHeaders,
  EndSessionConfiguration,
  EndSessionResult,
  ErrorCode,
  IOSCustomBrowser,
  LogoutConfiguration,
  OAuthAuthorizationErrorCode,
  OAuthTokenErrorCode,
  OIDCRegistrationErrorCode,
  RefreshConfiguration,
  RefreshResult,
  RegistrationConfiguration,
  RegistrationResponse,
  ResumePendingAuthorizeConfiguration,
  RevokeAuthConfiguration,
  RevokeConfiguration,
  ServiceConfiguration,
} from 'react-native-app-auth';

// Exact type equality that also tells `any` apart from everything else.
type Equal<A, B> = (<T>() => T extends A ? 1 : 2) extends <T>() => T extends B ? 1 : 2
  ? true
  : false;
type Expect<T extends true> = T;

const issuer = 'https://issuer.example';
// Configs declared with each flow type, as apps declare them.
const config: AuthConfiguration = {
  issuer,
  clientId: 'client-id',
  redirectUrl: 'com.example.app:/oauthredirect',
  scopes: ['openid', 'profile'],
};
const codeConfig: CodeAuthConfiguration = { ...config, skipCodeExchange: true };
const options: AuthOptions = config;
// @ts-expect-error skipping the exchange needs CodeAuthConfiguration, not AuthConfiguration
const bad: AuthConfiguration = { ...config, skipCodeExchange: true };

export async function everyPublicCall(skipCodeExchange: boolean) {
  const prefetched = await prefetchConfiguration({ ...config, warmAndPrefetchChrome: true });

  const registration = await register({
    issuer,
    redirectUrls: ['com.example.app:/oauthredirect'],
    connectionTimeoutSeconds: 10,
    additionalHeaders: { 'X-Example': 'value' },
  });

  // The config type selects the result. A declared AuthConfiguration, an inline config
  // without the flag, or a literal false: tokens.
  const tokens = await authorize(config);
  const inlineTokens = await authorize({
    issuer,
    clientId: 'client-id',
    redirectUrl: 'com.example.app:/oauthredirect',
    scopes: ['openid'],
  });
  const explicitTokens = await authorize({ ...config, skipCodeExchange: false });
  // @ts-expect-error a full exchange consumes the authorization code
  tokens.authorizationCode;
  // Both additional-parameter maps are always present, empty when the provider sent nothing extra.
  const authorizeParameters: { [name: string]: string } = tokens.authorizeAdditionalParameters;
  const tokenParameters: { [name: string]: string } = tokens.tokenAdditionalParameters;

  // A declared CodeAuthConfiguration, or a literal true: the code.
  const code = await authorize(codeConfig);
  const inlineCode = await authorize({ ...config, skipCodeExchange: true });
  const verifier: string | undefined = code.codeVerifier;
  const nonce: string | undefined = code.nonce;
  // @ts-expect-error the code result carries no refresh token
  code.refreshToken;

  // An untyped config widens `skipCodeExchange: true` to boolean, so it resolves the union; declaring
  // the config or keeping the literal resolves the code.
  const untyped = { ...options, skipCodeExchange: true };
  const fromUntyped = await authorize(untyped);
  const literal = { ...options, skipCodeExchange: true as const };
  const fromLiteral = await authorize(literal);

  // A runtime boolean or an AnyAuthConfiguration: the union, which has to be narrowed.
  const either = await authorize({ ...options, skipCodeExchange });
  const anyConfig: AnyAuthConfiguration = { ...options, skipCodeExchange };
  const fromAnyConfig = await authorize(anyConfig);
  // @ts-expect-error refreshToken exists on only one member of the union
  either.refreshToken;
  if ('authorizationCode' in either) {
    type _code = Expect<Equal<typeof either, AuthorizeCodeResult>>;
  } else {
    type _tokens = Expect<Equal<typeof either, AuthorizeTokenResult>>;
  }

  // resumePendingAuthorize follows the same rule; no argument means the token flow.
  const resumed = await resumePendingAuthorize();
  const resumedFromConfig = await resumePendingAuthorize(config);
  const resumedCode = await resumePendingAuthorize({ skipCodeExchange: true, connectionTimeoutSeconds: 5 });
  const resumedEither = await resumePendingAuthorize({ skipCodeExchange });
  // The same header options as authorize, so the interrupted call's options fit.
  await resumePendingAuthorize({ additionalHeaders: { 'X-Every-Request': 'e' }, clientAuthMethod: 'post' });

  // refresh and prefetchConfiguration take either flow's config.
  const refreshed = await refresh(config, { refreshToken: 'refresh-token' });
  await refresh(codeConfig, { refreshToken: 'refresh-token' });
  // Without a new refresh token the key is absent: keep the one you sent.
  const nextRefreshToken: string = refreshed.refreshToken ?? 'refresh-token';
  // Every additional-parameter map is always present, empty when the provider sent nothing extra.
  const codeParameters: { [name: string]: string } = code.additionalParameters;
  const refreshParameters: { [name: string]: string } = refreshed.additionalParameters;
  const registrationParameters: { [name: string]: string } = registration.additionalParameters;
  await refresh(anyConfig, { refreshToken: 'refresh-token' });
  await prefetchConfiguration(codeConfig);

  // revoke resolves nothing on success and rejects with revoke_failed otherwise.
  const revoked = await revoke(
    { ...config, clientSecret: 'client-secret' },
    { tokenToRevoke: 'access-token', sendClientId: true, includeBasicAuth: true }
  );
  // revoke follows the native https rule and timeout option, so it takes the same keys.
  const revokeConfig: RevokeAuthConfiguration = {
    issuer: 'http://localhost:9010',
    clientId: 'client-id',
    dangerouslyAllowInsecureHttpRequests: true,
    connectionTimeoutSeconds: 10,
  };
  await revoke(revokeConfig, { tokenToRevoke: 'access-token' });
  // An authorize configuration is also a revoke configuration.
  const fromAuthorize: RevokeAuthConfiguration = config;

  // clientId is not needed to log out; the browser options are typed.
  const ended = await logout(
    {
      issuer,
      iosCustomBrowser: 'safari',
      iosPrefersEphemeralSession: true,
      androidAllowCustomBrowsers: ['chrome', 'firefoxCustomTab'],
      androidPrefersEphemeralSession: true,
      androidUseAuthTab: true,
    },
    { idToken: 'id-token', postLogoutRedirectUrl: 'com.example.app:/logout' }
  );
  // A 9.x inline logout config with a clientId still compiles.
  await logout(
    { issuer, clientId: 'client-id' },
    { idToken: 'id-token', postLogoutRedirectUrl: 'com.example.app:/logout' }
  );

  // cancel() takes nothing and says whether a flow was cancelled.
  const cancelled = await cancel();
  // @ts-expect-error cancel takes no arguments
  cancel(config);

  type _results = [
    Expect<Equal<typeof prefetched, boolean>>,
    Expect<Equal<typeof registration, RegistrationResponse>>,
    Expect<Equal<typeof tokens, AuthorizeTokenResult>>,
    Expect<Equal<typeof inlineTokens, AuthorizeTokenResult>>,
    Expect<Equal<typeof explicitTokens, AuthorizeTokenResult>>,
    Expect<Equal<typeof code, AuthorizeCodeResult>>,
    Expect<Equal<typeof inlineCode, AuthorizeCodeResult>>,
    Expect<Equal<typeof either, AuthorizeResult>>,
    Expect<Equal<typeof fromAnyConfig, AuthorizeResult>>,
    Expect<Equal<typeof fromUntyped, AuthorizeResult>>,
    Expect<Equal<typeof fromLiteral, AuthorizeCodeResult>>,
    Expect<Equal<typeof resumed, AuthorizeTokenResult | null>>,
    Expect<Equal<typeof resumedFromConfig, AuthorizeTokenResult | null>>,
    Expect<Equal<typeof resumedCode, AuthorizeCodeResult | null>>,
    Expect<Equal<typeof resumedEither, AuthorizeResult | null>>,
    Expect<Equal<typeof refreshed, RefreshResult>>,
    // A value the provider did not return is left out, never null.
    Expect<Equal<typeof tokens.refreshToken, string | undefined>>,
    Expect<Equal<typeof tokens.idToken, string | undefined>>,
    Expect<Equal<typeof tokens.accessTokenExpirationDate, string | undefined>>,
    Expect<Equal<typeof tokens.accessToken, string>>,
    Expect<Equal<typeof tokens.tokenType, string>>,
    Expect<Equal<typeof refreshed.refreshToken, string | undefined>>,
    Expect<Equal<typeof refreshed.idToken, string | undefined>>,
    Expect<Equal<typeof refreshed.accessTokenExpirationDate, string | undefined>>,
    Expect<Equal<typeof revoked, void>>,
    Expect<Equal<typeof ended, EndSessionResult>>,
    Expect<Equal<typeof cancelled, boolean>>,
  ];
  return [
    verifier,
    nonce,
    fromAuthorize,
    nextRefreshToken,
    authorizeParameters,
    tokenParameters,
    codeParameters,
    refreshParameters,
    registrationParameters,
  ];
}

// A hand-built result, as in a test mock, needs both maps.
// @ts-expect-error authorizeAdditionalParameters and tokenAdditionalParameters are missing
const mockTokens: AuthorizeTokenResult = { accessToken: 'access-token', tokenType: 'Bearer', scopes: [] };
// The same holds for the other results' additionalParameters.
// @ts-expect-error additionalParameters is missing
const mockCode: AuthorizeCodeResult = { authorizationCode: 'code', state: 'state', scopes: [] };
// @ts-expect-error additionalParameters is missing
const mockRefresh: RefreshResult = { accessToken: 'access-token', tokenType: 'Bearer' };
// @ts-expect-error additionalParameters is missing
const mockRegistration: RegistrationResponse = { clientId: 'client-id' };

export function invalidCalls() {
  // @ts-expect-error authorize needs a clientId
  authorize({ issuer, redirectUrl: 'com.example.app:/oauthredirect', scopes: ['openid'] });
  // @ts-expect-error authorize needs an issuer or a service configuration
  authorize({ clientId: 'client-id', redirectUrl: 'com.example.app:/oauthredirect', scopes: [] });
  // @ts-expect-error only the supported iOS browsers
  authorize({ ...config, iosCustomBrowser: 'edge' });
  // @ts-expect-error refresh needs the refresh token
  refresh(config, {});
}

const supportedCodes: AppAuthError['code'][] = [
  'user_cancelled',
  'flow_cancelled',
  'configuration_error',
  'authentication_in_progress',
  'authentication_failed',
  'invalid_request',
  'invalid_grant',
  'access_denied',
  'login_required',
  'account_selection_required',
  'invalid_client_metadata',
];
// A provider can return any `error` string, so the code is not limited to the known ones.
const providerCode: AppAuthError['code'] = 'mfa_required';

// isAppAuthError narrows a caught value; the OpenID Connect codes compare without a cast.
export function narrowsACaughtValue(error: unknown): boolean {
  if (isAppAuthError(error)) {
    type _narrowed = Expect<Equal<typeof error, AppAuthError>>;
    const nativeError: string | undefined = error.nativeError;
    return error.code === 'login_required' || error.code === 'interaction_required' || !nativeError;
  }
  // @ts-expect-error not narrowed: unknown has no code
  error.code;
  return false;
}

// Codes the library does not list still compare, and the known codes still narrow in a switch.
// (TypeScript keeps `string & {}` in a case branch, so the check is on the known part.)
export function comparesProviderCodes(error: unknown): string {
  if (!isAppAuthError(error)) return 'other';
  if (error.code === 'invalid_request_uri' || error.code === 'use_dpop_nonce') return 'retry';
  switch (error.code) {
    case 'user_cancelled':
    case 'flow_cancelled': {
      type _known = Expect<
        Equal<Extract<typeof error.code, ErrorCode>, 'user_cancelled' | 'flow_cancelled'>
      >;
      return 'cancelled';
    }
    default:
      return error.code;
  }
}

export function codeIsWiderThanErrorCode(error: AppAuthError): ErrorCode {
  // @ts-expect-error a provider code is not one of the known codes
  const known: ErrorCode = error.code;
  return known;
}

const timeouts: number[] = [SECOND_IN_MS, DEFAULT_TIMEOUT_IOS, DEFAULT_TIMEOUT_ANDROID];

const builtIn: BuiltInParameters = { login_hint: 'user@example.com', display: 'page', prompt: 'login' };
// OIDC allows several space-separated prompt values.
const severalPrompts: BuiltInParameters = { prompt: 'login consent' };
// @ts-expect-error the OIDC parameter is login_hint
const misspelt: BuiltInParameters = { login_prompt: 'user@example.com' };

// Every public type name is importable; these aliases keep the imports in use.
export type PublicTypes = [
  AdditionalHeaders,
  AndroidBrowser,
  AppAuthErrorCode,
  BaseAuthConfiguration,
  BaseConfiguration,
  BuiltInParameters,
  BuiltInRegistrationParameters,
  ClientAuthMethod,
  CustomHeaders,
  EndSessionConfiguration,
  ErrorCode,
  IOSCustomBrowser,
  LogoutConfiguration,
  OAuthAuthorizationErrorCode,
  OAuthTokenErrorCode,
  OIDCRegistrationErrorCode,
  RefreshConfiguration,
  RegistrationConfiguration,
  ResumePendingAuthorizeConfiguration,
  RevokeAuthConfiguration,
  RevokeConfiguration,
  ServiceConfiguration,
];
export {
  bad,
  builtIn,
  severalPrompts,
  misspelt,
  mockTokens,
  mockCode,
  mockRefresh,
  mockRegistration,
  supportedCodes,
  providerCode,
  timeouts,
};
