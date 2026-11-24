/**
 * Request shapes sent across the TurboModule boundary. Not read by Codegen (the spec takes `Object`).
 * The JS adapter builds exactly these objects; the Kotlin and Swift parsers accept exactly these keys.
 * `test-fixtures/request-matrix.json` pins the adapter output for each public call.
 *
 * Defaulting rule: JS applies protocol defaults (useNonce, usePKCE, clientAuthMethod,
 * skipCodeExchange, dangerouslyAllowInsecureHttpRequests, the android* and ios* flags) so every
 * boolean below is always present. JS does not apply platform defaults: `connectionTimeoutSeconds`
 * is sent only when the app set it, and each platform applies its own default when it is absent
 * (iOS 60, Android 15, unchanged from 9.x).
 */
import type {
  AdditionalHeaders,
  AndroidBrowser,
  ClientAuthMethod,
  CustomHeaders,
  IOSCustomBrowser,
  ServiceConfiguration,
} from './types';

type Discovery = {
  issuer?: string;
  serviceConfiguration?: ServiceConfiguration;
};

type Connection = {
  /** Per endpoint (`authorize`, `token`, `register`). Applied by both platforms in 10.0 (9.x: Android only). */
  customHeaders?: CustomHeaders;
  /** Applied to every HTTP request made by this call. Applied by both platforms in 10.0 (9.x: iOS only). */
  additionalHeaders?: AdditionalHeaders;
  /** Seconds. Absent means the platform default. */
  connectionTimeoutSeconds?: number;
  /** 10.0: allows plain `http://` only. The 9.x trust-all TLS mode is removed. */
  dangerouslyAllowInsecureHttpRequests: boolean;
};

export type PrefetchConfigurationRequest = Discovery &
  Connection & {
    warmAndPrefetchChrome: boolean;
    /** 10.0: the warm-up binds the browser this list selects, as authorize does (9.x: always Chrome). */
    androidAllowCustomBrowsers?: AndroidBrowser[];
  };

export type RegisterRequest = Discovery &
  Connection & {
    redirectUrls: string[];
    responseTypes?: string[];
    grantTypes?: string[];
    subjectType?: string;
    tokenEndpointAuthMethod?: string;
    additionalParameters?: Record<string, string>;
  };

export type AuthorizeRequest = Discovery &
  Connection & {
    clientId: string;
    clientSecret?: string;
    redirectUrl: string;
    scopes: string[];
    additionalParameters?: Record<string, string>;
    useNonce: boolean;
    usePKCE: boolean;
    clientAuthMethod: ClientAuthMethod;
    skipCodeExchange: boolean;
    iosCustomBrowser?: IOSCustomBrowser;
    iosPrefersEphemeralSession: boolean;
    androidAllowCustomBrowsers?: AndroidBrowser[];
    androidTrustedWebActivity: boolean;
    androidPrefersEphemeralSession: boolean;
    /** 10.0: new; `true` unless the app passes `false`. */
    androidUseAuthTab: boolean;
  };

export type ResumePendingAuthorizeRequest = Connection & {
  additionalParameters?: Record<string, string>;
  clientSecret?: string;
  clientAuthMethod: ClientAuthMethod;
  skipCodeExchange: boolean;
};

export type RefreshRequest = Discovery &
  Connection & {
    clientId: string;
    clientSecret?: string;
    redirectUrl: string;
    refreshToken: string;
    scopes: string[];
    additionalParameters: Record<string, string>;
    clientAuthMethod: ClientAuthMethod;
    iosCustomBrowser?: IOSCustomBrowser;
    androidAllowCustomBrowsers?: AndroidBrowser[];
  };

export type LogoutRequest = Discovery & {
  idToken: string;
  postLogoutRedirectUrl: string;
  additionalParameters?: Record<string, string>;
  dangerouslyAllowInsecureHttpRequests: boolean;
  iosCustomBrowser?: IOSCustomBrowser;
  iosPrefersEphemeralSession: boolean;
  androidAllowCustomBrowsers?: AndroidBrowser[];
  androidPrefersEphemeralSession: boolean;
  androidUseAuthTab: boolean;
};

/**
 * 10.0: revoke runs in the native cores, which follow no redirect. One of `revocationEndpoint`
 * (used as is) or `issuer` (for discovery) is present. Unlike the other requests, JS resolves the
 * timeout: 15 seconds on both platforms unless the app set it.
 */
export type RevokeRequest = {
  issuer?: string;
  revocationEndpoint?: string;
  clientId: string;
  /** Present only with `includeBasicAuth`. */
  clientSecret?: string;
  tokenToRevoke: string;
  sendClientId: boolean;
  includeBasicAuth: boolean;
  dangerouslyAllowInsecureHttpRequests: boolean;
  connectionTimeoutSeconds: number;
};
