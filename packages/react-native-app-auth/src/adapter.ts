/**
 * Builds the request object for each native call from the public configuration. Pure: no
 * validation, no platform logic. The objects go to the TurboModule as they are; each native
 * module applies its platform defaults (the timeout) itself.
 *
 * Defaults follow `requests.ts`: protocol flags are always present, everything else is present
 * only when the app set it. A value counts as set unless it is `undefined`, the rule JavaScript
 * default parameters used in 9.x, so a `null` passes through to native unchanged. Android reads
 * it as `null`; React Native drops `null` values from the dictionary iOS receives, so iOS reads it
 * as absent.
 */
import type {
  AnyAuthConfiguration,
  EndSessionConfiguration,
  LogoutConfiguration,
  RefreshConfiguration,
  RegistrationConfiguration,
  ResumePendingAuthorizeConfiguration,
  RevokeAuthConfiguration,
  RevokeConfiguration,
} from './types';
import type {
  AuthorizeRequest,
  LogoutRequest,
  PrefetchConfigurationRequest,
  RefreshRequest,
  RegisterRequest,
  ResumePendingAuthorizeRequest,
  RevokeRequest,
} from './requests';
import { DEFAULT_TIMEOUT_ANDROID } from './constants';

const withDefault = <T>(value: T | undefined, fallback: T): T =>
  value === undefined ? fallback : value;

// Drops keys whose value is `undefined`, so an option the app did not set is absent.
const definedOnly = <T extends object>(request: T): T =>
  Object.fromEntries(Object.entries(request).filter(([, value]) => value !== undefined)) as T;

export const buildPrefetchConfigurationRequest = (
  config: AnyAuthConfiguration
): PrefetchConfigurationRequest =>
  definedOnly({
    issuer: config.issuer,
    serviceConfiguration: config.serviceConfiguration,
    customHeaders: config.customHeaders,
    additionalHeaders: config.additionalHeaders,
    connectionTimeoutSeconds: config.connectionTimeoutSeconds,
    dangerouslyAllowInsecureHttpRequests: withDefault(
      config.dangerouslyAllowInsecureHttpRequests,
      false
    ),
    warmAndPrefetchChrome: withDefault(config.warmAndPrefetchChrome, false),
    androidAllowCustomBrowsers: config.androidAllowCustomBrowsers,
  });

export const buildRegisterRequest = (config: RegistrationConfiguration): RegisterRequest =>
  definedOnly({
    issuer: config.issuer,
    serviceConfiguration: config.serviceConfiguration,
    customHeaders: config.customHeaders,
    additionalHeaders: config.additionalHeaders,
    connectionTimeoutSeconds: config.connectionTimeoutSeconds,
    dangerouslyAllowInsecureHttpRequests: withDefault(
      config.dangerouslyAllowInsecureHttpRequests,
      false
    ),
    redirectUrls: config.redirectUrls,
    responseTypes: config.responseTypes,
    grantTypes: config.grantTypes,
    subjectType: config.subjectType,
    tokenEndpointAuthMethod: config.tokenEndpointAuthMethod,
    additionalParameters: config.additionalParameters,
  });

export const buildAuthorizeRequest = (config: AnyAuthConfiguration): AuthorizeRequest =>
  definedOnly({
    issuer: config.issuer,
    serviceConfiguration: config.serviceConfiguration,
    customHeaders: config.customHeaders,
    additionalHeaders: config.additionalHeaders,
    connectionTimeoutSeconds: config.connectionTimeoutSeconds,
    dangerouslyAllowInsecureHttpRequests: withDefault(
      config.dangerouslyAllowInsecureHttpRequests,
      false
    ),
    clientId: config.clientId,
    clientSecret: config.clientSecret,
    redirectUrl: config.redirectUrl,
    scopes: config.scopes,
    additionalParameters: config.additionalParameters,
    useNonce: withDefault(config.useNonce, true),
    usePKCE: withDefault(config.usePKCE, true),
    clientAuthMethod: withDefault(config.clientAuthMethod, 'basic'),
    skipCodeExchange: withDefault(config.skipCodeExchange, false),
    iosCustomBrowser: config.iosCustomBrowser,
    iosPrefersEphemeralSession: withDefault(config.iosPrefersEphemeralSession, false),
    androidAllowCustomBrowsers: config.androidAllowCustomBrowsers,
    androidTrustedWebActivity: withDefault(config.androidTrustedWebActivity, false),
    androidPrefersEphemeralSession: withDefault(config.androidPrefersEphemeralSession, false),
    androidUseAuthTab: withDefault(config.androidUseAuthTab, true),
  });

export const buildResumePendingAuthorizeRequest = (
  config: ResumePendingAuthorizeConfiguration = {}
): ResumePendingAuthorizeRequest =>
  definedOnly({
    customHeaders: config.customHeaders,
    additionalHeaders: config.additionalHeaders,
    connectionTimeoutSeconds: config.connectionTimeoutSeconds,
    dangerouslyAllowInsecureHttpRequests: withDefault(
      config.dangerouslyAllowInsecureHttpRequests,
      false
    ),
    additionalParameters: config.additionalParameters,
    clientSecret: config.clientSecret,
    clientAuthMethod: withDefault(config.clientAuthMethod, 'basic'),
    skipCodeExchange: withDefault(config.skipCodeExchange, false),
  });

export const buildRefreshRequest = (
  config: AnyAuthConfiguration,
  refreshConfig: RefreshConfiguration
): RefreshRequest =>
  definedOnly({
    issuer: config.issuer,
    serviceConfiguration: config.serviceConfiguration,
    customHeaders: config.customHeaders,
    additionalHeaders: config.additionalHeaders,
    connectionTimeoutSeconds: config.connectionTimeoutSeconds,
    dangerouslyAllowInsecureHttpRequests: withDefault(
      config.dangerouslyAllowInsecureHttpRequests,
      false
    ),
    clientId: config.clientId,
    clientSecret: config.clientSecret,
    redirectUrl: config.redirectUrl,
    refreshToken: refreshConfig.refreshToken,
    scopes: config.scopes,
    additionalParameters: withDefault<Record<string, string>>(config.additionalParameters, {}),
    clientAuthMethod: withDefault(config.clientAuthMethod, 'basic'),
    iosCustomBrowser: config.iosCustomBrowser,
    androidAllowCustomBrowsers: config.androidAllowCustomBrowsers,
  });

export const buildLogoutRequest = (
  config: EndSessionConfiguration,
  logoutConfig: LogoutConfiguration
): LogoutRequest =>
  definedOnly({
    issuer: config.issuer,
    serviceConfiguration: config.serviceConfiguration,
    idToken: logoutConfig.idToken,
    postLogoutRedirectUrl: logoutConfig.postLogoutRedirectUrl,
    additionalParameters: config.additionalParameters,
    dangerouslyAllowInsecureHttpRequests: withDefault(
      config.dangerouslyAllowInsecureHttpRequests,
      false
    ),
    iosCustomBrowser: config.iosCustomBrowser,
    iosPrefersEphemeralSession: withDefault(config.iosPrefersEphemeralSession, false),
    androidAllowCustomBrowsers: config.androidAllowCustomBrowsers,
    androidPrefersEphemeralSession: withDefault(config.androidPrefersEphemeralSession, false),
    androidUseAuthTab: withDefault(config.androidUseAuthTab, true),
  });

export const buildRevokeRequest = (
  config: RevokeAuthConfiguration,
  revokeConfig: RevokeConfiguration
): RevokeRequest => {
  const revocationEndpoint = config.serviceConfiguration?.revocationEndpoint || undefined;
  const includeBasicAuth = withDefault(revokeConfig.includeBasicAuth, false);
  return definedOnly({
    issuer: revocationEndpoint ? undefined : config.issuer,
    revocationEndpoint,
    clientId: config.clientId,
    clientSecret: includeBasicAuth ? config.clientSecret : undefined,
    tokenToRevoke: revokeConfig.tokenToRevoke,
    sendClientId: withDefault(revokeConfig.sendClientId, false),
    includeBasicAuth,
    dangerouslyAllowInsecureHttpRequests: withDefault(
      config.dangerouslyAllowInsecureHttpRequests,
      false
    ),
    connectionTimeoutSeconds: config.connectionTimeoutSeconds ?? DEFAULT_TIMEOUT_ANDROID,
  });
};
