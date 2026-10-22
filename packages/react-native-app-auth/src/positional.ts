/**
 * The 9.x native calls: per-platform positional arguments built from a request object. Exists
 * only while the legacy module is the native boundary; the TurboModule step deletes this file and sends the
 * request objects instead.
 */
import type { PlatformOSType } from 'react-native';
import { DEFAULT_TIMEOUT_ANDROID, DEFAULT_TIMEOUT_IOS, SECOND_IN_MS } from './constants';
import type {
  AuthorizeRequest,
  LogoutRequest,
  PrefetchConfigurationRequest,
  RefreshRequest,
  RegisterRequest,
  ResumePendingAuthorizeRequest,
} from './requests';
import type { AnyAuthConfiguration } from './types';

// 9.x `convertTimeoutForPlatform`: the platform default when unset, then milliseconds on Android.
const convertTimeoutForPlatform = (
  platform: PlatformOSType,
  connectionTimeout: number = platform === 'ios' ? DEFAULT_TIMEOUT_IOS : DEFAULT_TIMEOUT_ANDROID
): number => (platform === 'android' ? connectionTimeout * SECOND_IN_MS : connectionTimeout);

/** Fields Android's 9.x `prefetchConfiguration` receives but never reads; the 10.0 request drops them. */
export type LegacyPrefetchFields = Pick<AnyAuthConfiguration, 'redirectUrl' | 'clientId' | 'scopes'>;

export const toPositionalArgs = {
  /** Android only; 9.x makes no native call on other platforms. */
  prefetchConfiguration: (
    platform: PlatformOSType,
    request: PrefetchConfigurationRequest,
    legacy: LegacyPrefetchFields
  ): unknown[] => [
    request.warmAndPrefetchChrome,
    request.issuer,
    legacy.redirectUrl,
    legacy.clientId,
    legacy.scopes,
    request.serviceConfiguration,
    request.dangerouslyAllowInsecureHttpRequests,
    request.customHeaders,
    convertTimeoutForPlatform(platform, request.connectionTimeoutSeconds),
  ],

  register: (platform: PlatformOSType, request: RegisterRequest): unknown[] => {
    const args: unknown[] = [
      request.issuer,
      request.redirectUrls,
      request.responseTypes,
      request.grantTypes,
      request.subjectType,
      request.tokenEndpointAuthMethod,
      request.additionalParameters,
      request.serviceConfiguration,
      convertTimeoutForPlatform(platform, request.connectionTimeoutSeconds),
    ];

    if (platform === 'android') {
      args.push(request.dangerouslyAllowInsecureHttpRequests);
      args.push(request.customHeaders);
    }

    if (platform === 'ios') {
      args.push(request.additionalHeaders);
    }

    return args;
  },

  authorize: (platform: PlatformOSType, request: AuthorizeRequest): unknown[] => {
    const args: unknown[] = [
      request.issuer,
      request.redirectUrl,
      request.clientId,
      request.clientSecret,
      request.scopes,
      request.additionalParameters,
      request.serviceConfiguration,
      request.skipCodeExchange,
      convertTimeoutForPlatform(platform, request.connectionTimeoutSeconds),
    ];

    if (platform === 'android') {
      args.push(request.useNonce);
      args.push(request.usePKCE);
      args.push(request.clientAuthMethod);
      args.push(request.dangerouslyAllowInsecureHttpRequests);
      args.push(request.customHeaders);
      args.push(request.androidAllowCustomBrowsers ?? null);
      args.push(request.androidTrustedWebActivity);
      args.push(request.androidPrefersEphemeralSession);
    }

    if (platform === 'ios') {
      args.push(request.additionalHeaders);
      args.push(request.useNonce);
      args.push(request.usePKCE);
      args.push(request.iosCustomBrowser ?? null);
      args.push(request.iosPrefersEphemeralSession);
    }

    return args;
  },

  /** Android only; 9.x resolves `null` on other platforms without a native call. */
  resumePendingAuthorize: (
    platform: PlatformOSType,
    request: ResumePendingAuthorizeRequest
  ): unknown[] => [
    request.additionalParameters,
    convertTimeoutForPlatform(platform, request.connectionTimeoutSeconds),
    request.customHeaders,
    request.dangerouslyAllowInsecureHttpRequests,
    request.clientSecret,
    request.clientAuthMethod,
    request.skipCodeExchange,
  ],

  refresh: (platform: PlatformOSType, request: RefreshRequest): unknown[] => {
    const args: unknown[] = [
      request.issuer,
      request.redirectUrl,
      request.clientId,
      request.clientSecret,
      request.refreshToken,
      request.scopes,
      request.additionalParameters,
      request.serviceConfiguration,
      convertTimeoutForPlatform(platform, request.connectionTimeoutSeconds),
    ];

    if (platform === 'android') {
      args.push(request.clientAuthMethod);
      args.push(request.dangerouslyAllowInsecureHttpRequests);
      args.push(request.customHeaders);
      args.push(request.androidAllowCustomBrowsers ?? null);
    }

    if (platform === 'ios') {
      args.push(request.additionalHeaders);
      args.push(request.iosCustomBrowser ?? null);
    }

    return args;
  },

  logout: (platform: PlatformOSType, request: LogoutRequest): unknown[] => {
    const args: unknown[] = [
      request.issuer,
      request.idToken,
      request.postLogoutRedirectUrl,
      request.serviceConfiguration,
      request.additionalParameters,
    ];

    if (platform === 'android') {
      args.push(request.dangerouslyAllowInsecureHttpRequests);
      args.push(request.androidAllowCustomBrowsers ?? null);
    }

    if (platform === 'ios') {
      args.push(request.iosCustomBrowser ?? null);
      args.push(request.iosPrefersEphemeralSession);
    }

    return args;
  },
};
