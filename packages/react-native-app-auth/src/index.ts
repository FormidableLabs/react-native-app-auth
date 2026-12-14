import { Platform } from 'react-native';
import NativeRNAppAuth from './NativeRNAppAuth';
import type { Spec } from './NativeRNAppAuth';
import {
  buildAuthorizeRequest,
  buildLogoutRequest,
  buildPrefetchConfigurationRequest,
  buildRefreshRequest,
  buildRegisterRequest,
  buildResumePendingAuthorizeRequest,
  buildRevokeRequest,
} from './adapter';
import { configurationError, wrapNativeAuthPromise } from './errors';
import type {
  AnyAuthConfiguration,
  AppAuthError,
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
  RevokeAuthConfiguration,
  RevokeConfiguration,
} from './types';
import { validateRevoke } from './revoke';
import {
  validateAdditionalHeaders,
  validateAuthorizationParameters,
  validateClientAuthMethod,
  validateClientId,
  validateConfigurationObject,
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
export { isAppAuthError } from './errors';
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
  RevokeAuthConfiguration,
  RevokeConfiguration,
  ServiceConfiguration,
} from './types';

const linkingErrorMessage = (): string =>
  "The package 'react-native-app-auth' doesn't seem to be linked. Make sure: \n\n" +
  (Platform.OS === 'ios' ? "- You have run 'pod install'\n" : '') +
  '- You rebuilt the app after installing the package\n' +
  '- You are not using Expo Go\n';

// Checked when a call is made, not on import, so importing the package never throws (as in 9.x).
const nativeModule = (): Spec => {
  if (!NativeRNAppAuth) {
    throw configurationError(linkingErrorMessage());
  }
  return NativeRNAppAuth;
};

// Native results keep the per-platform shapes pinned in test-fixtures/result-shapes.json, where an
// absent value is an absent key. Only the fields RFC 6749 requires are checked here.
const callNative = <T>(call: (module: Spec) => Promise<unknown>): Promise<T> =>
  wrapNativeAuthPromise(call(nativeModule()) as Promise<T>);

const resultError = (code: string, message: string): AppAuthError => {
  const error = new Error(message) as AppAuthError;
  error.code = code;
  return error;
};

const hasString = (result: unknown, key: string): boolean => {
  const value = (result as Record<string, unknown> | null)?.[key];
  return typeof value === 'string' && value !== '';
};

/** Rejects a code result without its code, and a token result without its token or type. */
const requireFields = <T>(result: T, codeResult: boolean, failure: string): T => {
  if (codeResult) {
    if (!hasString(result, 'authorizationCode')) {
      throw resultError('authentication_failed', 'The authorization response has no code');
    }
  } else {
    const missing = ['accessToken', 'tokenType'].filter((key) => !hasString(result, key));
    if (missing.length > 0) {
      throw resultError(failure, `The token response has no ${missing.join(' or ')}`);
    }
  }
  return result;
};

// Every public call is async, so a configuration error (a failed check, a missing configuration,
// the linking error) rejects with `configuration_error` and never throws synchronously. Up to the
// native call the body runs synchronously, as before.

/**
 * Resolves `true` when Android's native prefetch settles successfully and `false` when it rejects.
 * Other platforms check the configuration, then resolve `false` without a native call.
 */
export const prefetchConfiguration = async (config: AnyAuthConfiguration): Promise<boolean> => {
  validateConfigurationObject(config, 'configuration');
  const request = buildPrefetchConfigurationRequest(config);
  validateIssuerOrServiceConfigurationEndpoints(config.issuer, config.serviceConfiguration);
  validateClientId(config.clientId);
  validateRedirectUrl(config.redirectUrl);
  validateHeaders(config.customHeaders);
  validateAdditionalHeaders(config.additionalHeaders);
  validateConnectionTimeoutSeconds(config.connectionTimeoutSeconds);
  validateClientAuthMethod(config.clientAuthMethod);
  if (Platform.OS !== 'android') {
    return false;
  }

  // The linking error rejects; only the native promise maps to false.
  const pending = nativeModule().prefetchConfiguration(request);
  try {
    await pending;
    return true;
  } catch (error) {
    // The boolean hides why discovery failed; development builds say it.
    if (__DEV__) {
      console.warn('react-native-app-auth: prefetchConfiguration failed', error);
    }
    return false;
  }
};

export const register = async (config: RegistrationConfiguration): Promise<RegistrationResponse> => {
  validateConfigurationObject(config, 'configuration');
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

  const result = await callNative<RegistrationResponse>(module => module.registerClient(request));
  if (!hasString(result, 'clientId')) {
    throw resultError('registration_failed', 'The registration response has no clientId');
  }
  return result;
};

// The config type selects the flow and so the result type.
export function authorize(config: CodeAuthConfiguration): Promise<AuthorizeCodeResult>;
export function authorize(config: AuthConfiguration): Promise<AuthorizeTokenResult>;
export function authorize(config: AnyAuthConfiguration): Promise<AuthorizeResult>;
export async function authorize(config: AnyAuthConfiguration): Promise<AuthorizeResult> {
  validateConfigurationObject(config, 'configuration');
  const request = buildAuthorizeRequest(config);
  validateIssuerOrServiceConfigurationEndpoints(config.issuer, config.serviceConfiguration);
  validateClientId(config.clientId);
  validateRedirectUrl(config.redirectUrl);
  validateHeaders(config.customHeaders);
  validateAdditionalHeaders(config.additionalHeaders);
  validateConnectionTimeoutSeconds(config.connectionTimeoutSeconds);
  validateClientAuthMethod(config.clientAuthMethod);
  validateAuthorizationParameters(config.additionalParameters);

  const result = await callNative<AuthorizeResult>(module => module.authorize(request));
  return requireFields(result, request.skipCodeExchange === true, 'token_exchange_failed');
}

/**
 * Android only: claims an authorization result orphaned by process death. Other platforms check
 * the configuration, then resolve `null`.
 */
export function resumePendingAuthorize(
  config: ResumePendingAuthorizeConfiguration & { skipCodeExchange: true }
): Promise<AuthorizeCodeResult | null>;
export function resumePendingAuthorize(
  config?: ResumePendingAuthorizeConfiguration & { skipCodeExchange?: false }
): Promise<AuthorizeTokenResult | null>;
export function resumePendingAuthorize(
  config?: ResumePendingAuthorizeConfiguration
): Promise<AuthorizeResult | null>;
export async function resumePendingAuthorize(
  config: ResumePendingAuthorizeConfiguration = {}
): Promise<AuthorizeResult | null> {
  validateConfigurationObject(config, 'configuration');
  const request = buildResumePendingAuthorizeRequest(config);
  validateHeaders(config.customHeaders);
  validateAdditionalHeaders(config.additionalHeaders);
  validateConnectionTimeoutSeconds(config.connectionTimeoutSeconds);
  validateClientAuthMethod(config.clientAuthMethod);
  if (Platform.OS !== 'android') {
    return null;
  }

  const result = await callNative<AuthorizeResult | null>(module =>
    module.resumePendingAuthorize(request)
  );
  return result === null
    ? null
    : requireFields(result, request.skipCodeExchange === true, 'token_exchange_failed');
}

export const refresh = async (
  config: AnyAuthConfiguration,
  refreshConfig: RefreshConfiguration
): Promise<RefreshResult> => {
  validateConfigurationObject(config, 'configuration');
  validateConfigurationObject(refreshConfig, 'refresh configuration');
  const request = buildRefreshRequest(config, refreshConfig);
  validateIssuerOrServiceConfigurationEndpoints(config.issuer, config.serviceConfiguration);
  validateClientId(config.clientId);
  validateRedirectUrl(config.redirectUrl);
  validateHeaders(config.customHeaders);
  validateAdditionalHeaders(config.additionalHeaders);
  validateConnectionTimeoutSeconds(config.connectionTimeoutSeconds);
  validateClientAuthMethod(config.clientAuthMethod);
  validateRefreshToken(refreshConfig.refreshToken);

  const result = await callNative<RefreshResult>(module => module.refresh(request));
  return requireFields(result, false, 'token_refresh_failed');
};

/**
 * Revokes a token (RFC 7009) in the native core, which follows no redirect. Resolves when the
 * endpoint answers 2xx; rejects with `revoke_failed` for any other status (3xx included), a network
 * failure or the timeout, with `service_configuration_fetch_error` when discovery fails, and with
 * `configuration_error` for invalid input.
 */
export const revoke = async (
  config: RevokeAuthConfiguration,
  revokeConfig: RevokeConfiguration
): Promise<void> => {
  validateRevoke(config, revokeConfig);
  const request = buildRevokeRequest(config, revokeConfig);
  await callNative(module => module.revoke(request));
};

export const logout = async (
  config: EndSessionConfiguration,
  logoutConfig: LogoutConfiguration
): Promise<EndSessionResult> => {
  validateConfigurationObject(config, 'configuration');
  validateConfigurationObject(logoutConfig, 'logout configuration');
  const request = buildLogoutRequest(config, logoutConfig);
  validateIssuerOrServiceConfigurationEndSessionEndpoint(config.issuer, config.serviceConfiguration);
  validateRedirectUrl(logoutConfig.postLogoutRedirectUrl);
  validateIdToken(logoutConfig.idToken);

  return callNative(module => module.logout(request));
};

/**
 * Cancels the authorize or logout in flight and closes its browser. Resolves `true` when a flow
 * was waiting for the browser and now rejects with `flow_cancelled`; `false` when nothing was in
 * flight or the flow was already exchanging the code, which then completes as usual.
 */
export const cancel = async (): Promise<boolean> => callNative(module => module.cancel());
