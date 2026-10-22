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
  AppAuthError,
  AppAuthErrorCode,
  AuthConfiguration,
  AuthorizeCodeResult,
  AuthorizeResult,
  AuthorizeTokenResult,
  BaseAuthConfiguration,
  BaseConfiguration,
  BuiltInParameters,
  BuiltInRegistrationParameters,
  ClientAuthMethod,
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
  RevokeConfiguration,
  ServiceConfiguration,
} from 'react-native-app-auth';

// Exact type equality that also tells `any` apart from everything else.
type Equal<A, B> = (<T>() => T extends A ? 1 : 2) extends <T>() => T extends B ? 1 : 2
  ? true
  : false;
type Expect<T extends true> = T;

const issuer = 'https://issuer.example';
const config: AuthConfiguration = {
  issuer,
  clientId: 'client-id',
  redirectUrl: 'com.example.app:/oauthredirect',
  scopes: ['openid', 'profile'],
};

export async function everyPublicCall(skipCodeExchange: boolean) {
  const prefetched = await prefetchConfiguration({ ...config, warmAndPrefetchChrome: true });

  const registration = await register({
    issuer,
    redirectUrls: ['com.example.app:/oauthredirect'],
    connectionTimeoutSeconds: 10,
    additionalHeaders: { 'X-Example': 'value' },
  });

  // No skipCodeExchange, or a literal false: the token result.
  const tokens = await authorize({
    issuer,
    clientId: 'client-id',
    redirectUrl: 'com.example.app:/oauthredirect',
    scopes: ['openid'],
  });
  const explicitTokens = await authorize({ ...config, skipCodeExchange: false });
  // @ts-expect-error a full exchange consumes the authorization code
  tokens.authorizationCode;

  // A literal true: the code result.
  const code = await authorize({ ...config, skipCodeExchange: true });
  const verifier: string | undefined = code.codeVerifier;
  // @ts-expect-error the code result carries no refresh token
  code.refreshToken;

  // A boolean, or a config declared as AuthConfiguration: the union, which has to be narrowed.
  const either = await authorize({ ...config, skipCodeExchange });
  const fromDeclaredConfig = await authorize(config);
  // @ts-expect-error refreshToken exists on only one member of the union
  either.refreshToken;
  if ('authorizationCode' in either) {
    type _code = Expect<Equal<typeof either, AuthorizeCodeResult>>;
  } else {
    type _tokens = Expect<Equal<typeof either, AuthorizeTokenResult>>;
  }

  const resumed = await resumePendingAuthorize();
  await resumePendingAuthorize({ skipCodeExchange: true, connectionTimeoutSeconds: 5 });

  const refreshed = await refresh(config, { refreshToken: 'refresh-token' });

  const response = await revoke(
    { ...config, clientSecret: 'client-secret' },
    { tokenToRevoke: 'access-token', sendClientId: true, includeBasicAuth: true }
  );
  const status: number = response.status;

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

  type _results = [
    Expect<Equal<typeof prefetched, boolean>>,
    Expect<Equal<typeof registration, RegistrationResponse>>,
    Expect<Equal<typeof tokens, AuthorizeTokenResult>>,
    Expect<Equal<typeof explicitTokens, AuthorizeTokenResult>>,
    Expect<Equal<typeof code, AuthorizeCodeResult>>,
    Expect<Equal<typeof either, AuthorizeResult>>,
    Expect<Equal<typeof fromDeclaredConfig, AuthorizeResult>>,
    Expect<Equal<typeof resumed, AuthorizeResult | null>>,
    Expect<Equal<typeof refreshed, RefreshResult>>,
    Expect<Equal<typeof response, Response>>,
    Expect<Equal<typeof ended, EndSessionResult>>,
  ];
  return [verifier, status];
}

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
  'invalid_client_metadata',
];
// @ts-expect-error not a code this library rejects with
const unknownCode: AppAuthError['code'] = 'not_a_code';

const timeouts: number[] = [SECOND_IN_MS, DEFAULT_TIMEOUT_IOS, DEFAULT_TIMEOUT_ANDROID];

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
  RevokeConfiguration,
  ServiceConfiguration,
];
export { supportedCodes, unknownCode, timeouts };
