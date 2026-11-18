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
} from './adapter';
import { wrapNativeAuthPromise } from './errors';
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
} from './types';
import {
  validateAdditionalHeaders,
  validateAuthorizationParameters,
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
export { isAppAuthError } from './errors';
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

const linkingErrorMessage = (): string =>
  "The package 'react-native-app-auth' doesn't seem to be linked. Make sure: \n\n" +
  (Platform.OS === 'ios' ? "- You have run 'pod install'\n" : '') +
  '- You rebuilt the app after installing the package\n' +
  '- You are not using Expo Go\n';

// Checked when a call is made, not on import, so importing the package never throws (as in 9.x).
const nativeModule = (): Spec => {
  if (!NativeRNAppAuth) {
    const error = new Error(linkingErrorMessage()) as AppAuthError;
    error.code = 'configuration_error';
    throw error;
  }
  return NativeRNAppAuth;
};

// Native results are not checked at runtime; their per-platform shapes are pinned in
// test-fixtures/result-shapes.json.
const callNative = <T>(call: (module: Spec) => Promise<unknown>): Promise<T> =>
  wrapNativeAuthPromise(call(nativeModule()) as Promise<T>);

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
  validateAdditionalHeaders(config.additionalHeaders);
  validateConnectionTimeoutSeconds(config.connectionTimeoutSeconds);

  // A synchronous throw (no native module) rejects, as in 9.x; only the native promise maps to false.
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

  return callNative(module => module.registerClient(request));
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
  validateAuthorizationParameters(config.additionalParameters);

  return callNative(module => module.authorize(request));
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
  if (Platform.OS !== 'android') {
    return Promise.resolve(null);
  }

  validateHeaders(config.customHeaders);
  validateConnectionTimeoutSeconds(config.connectionTimeoutSeconds);

  return callNative(module => module.resumePendingAuthorize(request));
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

  return callNative(module => module.refresh(request));
};

export const logout = (
  config: EndSessionConfiguration,
  logoutConfig: LogoutConfiguration
): Promise<EndSessionResult> => {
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
export const cancel = (): Promise<boolean> => callNative(module => module.cancel());
