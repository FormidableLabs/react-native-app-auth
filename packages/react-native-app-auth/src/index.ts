import { NativeModules, Platform } from 'react-native';
import {
  buildAuthorizeRequest,
  buildLogoutRequest,
  buildPrefetchConfigurationRequest,
  buildRefreshRequest,
  buildRegisterRequest,
  buildResumePendingAuthorizeRequest,
} from './adapter';
import { wrapNativeAuthPromise } from './errors';
import { toPositionalArgs } from './positional';
import type {
  AnyAuthConfiguration,
  AuthConfiguration,
  AuthorizeCodeResult,
  AuthorizeResult,
  AuthorizeTokenResult,
  CodeAuthConfiguration,
  EndSessionConfiguration,
  EndSessionResult,
  LogoutConfiguration,
  RefreshConfiguration,
  RefreshResult,
  RegistrationConfiguration,
  RegistrationResponse,
  ResumePendingAuthorizeConfiguration,
} from './types';
import {
  validateAdditionalHeaders,
  validateClientId,
  validateConnectionTimeoutSeconds,
  validateHeaders,
  validateIdToken,
  validateIssuerOrServiceConfigurationEndSessionEndpoint,
  validateIssuerOrServiceConfigurationEndpoints,
  validateIssuerOrServiceConfigurationRegistrationEndpoint,
  validateOptionalString,
  validateOptionalStringArray,
  validateRedirectUrl,
  validateRedirectUrls,
  validateRefreshToken,
} from './validate';

export { DEFAULT_TIMEOUT_ANDROID, DEFAULT_TIMEOUT_IOS, SECOND_IN_MS } from './constants';
export { revoke } from './revoke';
export type {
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
  RevokeConfiguration,
  ServiceConfiguration,
} from './types';

type LegacyNativeMethod = (...args: unknown[]) => unknown;

/** The 9.x native module, called with positional arguments until the module moves to the TurboModule. */
type LegacyNativeModule = Record<
  'prefetchConfiguration' | 'register' | 'authorize' | 'resumePendingAuthorize' | 'refresh' | 'logout',
  LegacyNativeMethod
>;

const { RNAppAuth } = NativeModules as { RNAppAuth: LegacyNativeModule };

// Native results are not checked at runtime; their per-platform shapes are pinned in
// test-fixtures/result-shapes.json.
const callNative = <T>(method: keyof LegacyNativeModule, args: unknown[]): Promise<T> =>
  wrapNativeAuthPromise(RNAppAuth[method](...args) as T | PromiseLike<T>);

// Every public call builds its request first: that reads the configuration exactly as the 9.x
// parameter destructuring did, so a missing configuration fails the same way.

/**
 * Resolves `true` when Android's native prefetch settles successfully and `false` when it rejects.
 * Other platforms resolve `false` without a native call.
 */
export const prefetchConfiguration = async (config: AnyAuthConfiguration): Promise<boolean> => {
  const request = buildPrefetchConfigurationRequest(config);
  if (Platform.OS !== 'android') {
    return false;
  }

  validateIssuerOrServiceConfigurationEndpoints(config.issuer, config.serviceConfiguration);
  validateClientId(config.clientId);
  validateRedirectUrl(config.redirectUrl);
  validateHeaders(config.customHeaders);
  validateConnectionTimeoutSeconds(config.connectionTimeoutSeconds);

  // A synchronous throw (no native module) rejects, as in 9.x; only the native promise maps to false.
  const pending = RNAppAuth.prefetchConfiguration(
    ...toPositionalArgs.prefetchConfiguration(Platform.OS, request, config)
  );
  try {
    await pending;
    return true;
  } catch {
    return false;
  }
};

export const register = (config: RegistrationConfiguration): Promise<RegistrationResponse> => {
  const request = buildRegisterRequest(config);
  validateIssuerOrServiceConfigurationRegistrationEndpoint(
    config.issuer,
    config.serviceConfiguration
  );
  validateHeaders(config.customHeaders);
  validateAdditionalHeaders(config.additionalHeaders);
  validateConnectionTimeoutSeconds(config.connectionTimeoutSeconds);
  validateRedirectUrls(config.redirectUrls);
  validateOptionalStringArray(config.responseTypes, 'responseTypes');
  validateOptionalStringArray(config.grantTypes, 'grantTypes');
  validateOptionalString(config.subjectType, 'subjectType');
  validateOptionalString(config.tokenEndpointAuthMethod, 'tokenEndpointAuthMethod');

  return callNative('register', toPositionalArgs.register(Platform.OS, request));
};

// The config type selects the flow and so the result type.
export function authorize(config: CodeAuthConfiguration): Promise<AuthorizeCodeResult>;
export function authorize(config: AuthConfiguration): Promise<AuthorizeTokenResult>;
export function authorize(config: AnyAuthConfiguration): Promise<AuthorizeResult>;
export function authorize(config: AnyAuthConfiguration): Promise<AuthorizeResult> {
  const request = buildAuthorizeRequest(config);
  validateIssuerOrServiceConfigurationEndpoints(config.issuer, config.serviceConfiguration);
  validateClientId(config.clientId);
  validateRedirectUrl(config.redirectUrl);
  validateHeaders(config.customHeaders);
  validateAdditionalHeaders(config.additionalHeaders);
  validateConnectionTimeoutSeconds(config.connectionTimeoutSeconds);

  return callNative('authorize', toPositionalArgs.authorize(Platform.OS, request));
}

/** Android only: claims an authorization result orphaned by process death. Other platforms resolve `null`. */
export function resumePendingAuthorize(
  config: ResumePendingAuthorizeConfiguration & { skipCodeExchange: true }
): Promise<AuthorizeCodeResult | null>;
export function resumePendingAuthorize(
  config?: ResumePendingAuthorizeConfiguration & { skipCodeExchange?: false }
): Promise<AuthorizeTokenResult | null>;
export function resumePendingAuthorize(
  config?: ResumePendingAuthorizeConfiguration
): Promise<AuthorizeResult | null>;
export function resumePendingAuthorize(
  config: ResumePendingAuthorizeConfiguration = {}
): Promise<AuthorizeResult | null> {
  const request = buildResumePendingAuthorizeRequest(config);
  const platform = Platform.OS;
  if (platform !== 'android') {
    return Promise.resolve(null);
  }

  validateHeaders(config.customHeaders);
  validateConnectionTimeoutSeconds(config.connectionTimeoutSeconds);

  return callNative(
    'resumePendingAuthorize',
    toPositionalArgs.resumePendingAuthorize(platform, request)
  );
}

export const refresh = (
  config: AnyAuthConfiguration,
  refreshConfig: RefreshConfiguration
): Promise<RefreshResult> => {
  const request = buildRefreshRequest(config, refreshConfig);
  validateIssuerOrServiceConfigurationEndpoints(config.issuer, config.serviceConfiguration);
  validateClientId(config.clientId);
  validateRedirectUrl(config.redirectUrl);
  validateHeaders(config.customHeaders);
  validateAdditionalHeaders(config.additionalHeaders);
  validateConnectionTimeoutSeconds(config.connectionTimeoutSeconds);
  validateRefreshToken(refreshConfig.refreshToken);

  return callNative('refresh', toPositionalArgs.refresh(Platform.OS, request));
};

export const logout = (
  config: EndSessionConfiguration,
  logoutConfig: LogoutConfiguration
): Promise<EndSessionResult> => {
  const request = buildLogoutRequest(config, logoutConfig);
  validateIssuerOrServiceConfigurationEndSessionEndpoint(config.issuer, config.serviceConfiguration);
  validateRedirectUrl(logoutConfig.postLogoutRedirectUrl);
  validateIdToken(logoutConfig.idToken);

  return callNative('logout', toPositionalArgs.logout(Platform.OS, request));
};
