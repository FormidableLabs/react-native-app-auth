/**
 * Public types for react-native-app-auth 10.0. Apps compile against this file; it is the real contract.
 * Every difference from the 9.x `index.d.ts` carries a `10.0:` comment and appears in the migration guide.
 */

export interface ServiceConfiguration {
  authorizationEndpoint: string;
  tokenEndpoint: string;
  revocationEndpoint?: string;
  registrationEndpoint?: string;
  endSessionEndpoint?: string;
}

export type BaseConfiguration =
  | { issuer?: string; serviceConfiguration: ServiceConfiguration }
  | { issuer: string; serviceConfiguration?: ServiceConfiguration };

/** 10.0: exported (was a private alias). */
export type CustomHeaders = {
  authorize?: Record<string, string>;
  token?: Record<string, string>;
  register?: Record<string, string>;
};

/** 10.0: exported (was a private alias). */
export type AdditionalHeaders = Record<string, string>;

export type ClientAuthMethod = 'basic' | 'post';
export type IOSCustomBrowser = 'safari' | 'chrome' | 'opera' | 'firefox';
export type AndroidBrowser =
  | 'chrome'
  | 'chromeCustomTab'
  | 'firefox'
  | 'firefoxCustomTab'
  | 'samsung'
  | 'samsungCustomTab';

export interface BuiltInRegistrationParameters {
  client_name?: string;
  logo_uri?: string;
  client_uri?: string;
  policy_uri?: string;
  tos_uri?: string;
}

export type RegistrationConfiguration = BaseConfiguration & {
  redirectUrls: string[];
  responseTypes?: string[];
  grantTypes?: string[];
  subjectType?: string;
  tokenEndpointAuthMethod?: string;
  additionalParameters?: BuiltInRegistrationParameters & { [name: string]: string };
  dangerouslyAllowInsecureHttpRequests?: boolean;
  customHeaders?: CustomHeaders;
  additionalHeaders?: AdditionalHeaders;
  /** 10.0: accepted at runtime since 7.x but missing from the types. */
  connectionTimeoutSeconds?: number;
};

export interface RegistrationResponse {
  clientId: string;
  /** 10.0: always present; an empty object when the response has no other parameters. */
  additionalParameters: { [name: string]: string };
  clientIdIssuedAt?: string;
  clientSecret?: string;
  clientSecretExpiresAt?: string;
  registrationAccessToken?: string;
  registrationClientUri?: string;
  tokenEndpointAuthMethod?: string;
}

export interface BuiltInParameters {
  display?: 'page' | 'popup' | 'touch' | 'wap';
  login_hint?: string;
  /** 10.0: also takes any string, for several space-separated values such as `'login consent'`. */
  prompt?: 'consent' | 'login' | 'none' | 'select_account' | (string & {});
}

export type BaseAuthConfiguration = BaseConfiguration & { clientId: string };

/** Everything `authorize`, `refresh` and `prefetchConfiguration` accept, except the flow selector. */
export type AuthOptions = BaseAuthConfiguration & {
  clientSecret?: string;
  scopes: string[];
  redirectUrl: string;
  additionalParameters?: BuiltInParameters & { [name: string]: string };
  clientAuthMethod?: ClientAuthMethod;
  /** 10.0: allows plain `http://` only, on both platforms (iOS refused nothing in 9.x). It also
   *  covers the browser pages `authorizationEndpoint` and `endSessionEndpoint`: without it, an
   *  `http://` page rejects with `configuration_error` before the browser opens. The trust-all TLS
   *  mode is gone; use a network security config (Android) or ATS exception (iOS) for self-signed
   *  development certificates. */
  dangerouslyAllowInsecureHttpRequests?: boolean;
  customHeaders?: CustomHeaders;
  additionalHeaders?: AdditionalHeaders;
  connectionTimeoutSeconds?: number;
  useNonce?: boolean;
  usePKCE?: boolean;
  warmAndPrefetchChrome?: boolean;
  iosCustomBrowser?: IOSCustomBrowser;
  androidAllowCustomBrowsers?: AndroidBrowser[];
  /** Opens the login as a Trusted Web Activity. Only a Custom Tab can be one, so `true` keeps the
   *  login on Custom Tabs even where the Auth Tab is supported. */
  androidTrustedWebActivity?: boolean;
  androidPrefersEphemeralSession?: boolean;
  iosPrefersEphemeralSession?: boolean;
  /** 10.0: opens the login in Chrome's Auth Tab when the browser supports it, Custom Tabs otherwise.
   *  Default `true`; `false` keeps Custom Tabs. */
  androidUseAuthTab?: boolean;
};

/**
 * The token flow: `authorize` exchanges the code and resolves tokens. Declare configs with this type.
 * 10.0: `skipCodeExchange` may only be `false` here. A config that skips the exchange is a
 * `CodeAuthConfiguration`, so the compiler knows which result `authorize` returns from the config's
 * type alone. A 9.x config object that set `skipCodeExchange: true` under this type fails to compile
 * and the error names the fix; configs that never set the flag change nothing.
 */
export type AuthConfiguration = AuthOptions & { skipCodeExchange?: false };

/** The code flow: `authorize` resolves the authorization code and the app exchanges it itself. */
export type CodeAuthConfiguration = AuthOptions & { skipCodeExchange: true };

/** Either flow, when the choice is only known at runtime. `authorize` then resolves the union. */
export type AnyAuthConfiguration = AuthOptions & { skipCodeExchange?: boolean };

/** 10.0: `clientId` is no longer required (9.x required it and never used it). Browser options
 *  that the runtime already honoured are now typed. */
export type EndSessionConfiguration = BaseConfiguration & {
  /** Accepted so 9.x logout configs still compile; logout does not send it. */
  clientId?: string;
  additionalParameters?: { [name: string]: string };
  dangerouslyAllowInsecureHttpRequests?: boolean;
  iosPrefersEphemeralSession?: boolean;
  iosCustomBrowser?: IOSCustomBrowser;
  androidAllowCustomBrowsers?: AndroidBrowser[];
  /** 10.0: new. The library owns the Android browser step, so logout gets the same options as authorize. */
  androidPrefersEphemeralSession?: boolean;
  /** 10.0: new, as for authorize. Default `true`. */
  androidUseAuthTab?: boolean;
};

/**
 * Result of a full authorization (code exchanged for tokens).
 * 10.0: `authorizationCode` is no longer typed as present here. It never was on either platform.
 * 10.0: `accessTokenExpirationDate`, `idToken` and `refreshToken` are optional. A value the provider
 * did not return is left out on both platforms (9.x returned `""` on iOS and `null` on Android).
 * 10.0: `authorizeAdditionalParameters` and `tokenAdditionalParameters` are always present.
 */
export interface AuthorizeTokenResult {
  accessToken: string;
  /** Absent when the token response has no `expires_in`. */
  accessTokenExpirationDate?: string;
  /** Extra parameters from the authorization response; an empty object when there were none. */
  authorizeAdditionalParameters: { [name: string]: string };
  /** Extra parameters from the token response; an empty object when there were none. */
  tokenAdditionalParameters: { [name: string]: string };
  /** Absent when the provider returned no ID token, for example without the `openid` scope. */
  idToken?: string;
  /** Absent when the provider issued no refresh token, for example without `offline_access`. */
  refreshToken?: string;
  tokenType: string;
  scopes: string[];
}

/**
 * Result of `authorize({ skipCodeExchange: true })`: the code and what the app needs to exchange it.
 * 10.0: a separate type. In 9.x this case was mis-typed as `AuthorizeResult` with required token fields
 * that were empty strings (iOS) or null (Android).
 */
export interface AuthorizeCodeResult {
  authorizationCode: string;
  state: string;
  scopes: string[];
  /** 10.0: always present; an empty object when the authorization response has no other parameters. */
  additionalParameters: { [name: string]: string };
  /** Present when PKCE was used. */
  codeVerifier?: string;
  /** The nonce sent with the request; present when one was sent (`useNonce`, the default, or
   *  `additionalParameters.nonce`). The server that exchanges the code checks the ID token's `nonce`
   *  against it. */
  nonce?: string;
  /** Only when the provider returned tokens on the front channel (hybrid flows). */
  accessToken?: string;
  accessTokenExpirationDate?: string;
  idToken?: string;
  tokenType?: string;
}

/** 10.0: a union. `authorize` picks the member from the config type (`AuthConfiguration` → tokens,
 *  `CodeAuthConfiguration` → code, `AnyAuthConfiguration` → this union). */
export type AuthorizeResult = AuthorizeTokenResult | AuthorizeCodeResult;

/** 10.0: as for `AuthorizeTokenResult`, a value the provider did not return is left out. */
export interface RefreshResult {
  accessToken: string;
  accessTokenExpirationDate?: string;
  /** 10.0: always present; an empty object when the token response has no other parameters. */
  additionalParameters: { [name: string]: string };
  idToken?: string;
  /** 10.0: absent, never `null`, when the provider did not issue a new refresh token. Keep the one
   *  you sent. */
  refreshToken?: string;
  tokenType: string;
}

/** 10.0: named (was an inline type). Every `AuthConfiguration` is one, so the same object fits. */
export type RevokeAuthConfiguration = BaseAuthConfiguration & {
  /** Needed for `includeBasicAuth`. */
  clientSecret?: string;
  /** 10.0: allows plain `http://` for discovery and the revocation endpoint. */
  dangerouslyAllowInsecureHttpRequests?: boolean;
  /** 10.0: applies to revoke. Default 15 seconds on both platforms. */
  connectionTimeoutSeconds?: number;
};

export interface RevokeConfiguration {
  tokenToRevoke: string;
  sendClientId?: boolean;
  includeBasicAuth?: boolean;
}

export interface RefreshConfiguration {
  refreshToken: string;
}

export interface LogoutConfiguration {
  idToken: string;
  postLogoutRedirectUrl: string;
}

export interface EndSessionResult {
  idTokenHint: string;
  postLogoutRedirectUri: string;
  state: string;
}

export type ResumePendingAuthorizeConfiguration = {
  additionalParameters?: { [name: string]: string };
  clientSecret?: string;
  clientAuthMethod?: ClientAuthMethod;
  skipCodeExchange?: boolean;
  dangerouslyAllowInsecureHttpRequests?: boolean;
  customHeaders?: CustomHeaders;
  /** 10.0: new. Applied to the code exchange, as in authorize. */
  additionalHeaders?: AdditionalHeaders;
  connectionTimeoutSeconds?: number;
};

// https://tools.ietf.org/html/rfc6749#section-4.1.2.1
// and https://openid.net/specs/openid-connect-core-1_0.html#AuthError
export type OAuthAuthorizationErrorCode =
  | 'invalid_request'
  | 'unauthorized_client'
  | 'access_denied'
  | 'unsupported_response_type'
  | 'invalid_scope'
  | 'server_error'
  | 'temporarily_unavailable'
  /** 10.0: typed. OpenID Connect codes, common with `prompt: 'none'`. */
  | 'login_required'
  | 'interaction_required'
  | 'consent_required'
  | 'account_selection_required';
// https://tools.ietf.org/html/rfc6749#section-5.2
export type OAuthTokenErrorCode =
  | 'invalid_request'
  | 'invalid_client'
  | 'invalid_grant'
  | 'unauthorized_client'
  | 'unsupported_grant_type'
  | 'invalid_scope';
// https://openid.net/specs/openid-connect-registration-1_0.html#RegistrationError
export type OIDCRegistrationErrorCode = 'invalid_redirect_uri' | 'invalid_client_metadata';
export type AppAuthErrorCode =
  | 'service_configuration_fetch_error'
  | 'authentication_failed'
  | 'token_refresh_failed'
  | 'token_exchange_failed'
  | 'registration_failed'
  | 'browser_not_found'
  | 'end_session_failed'
  | 'authentication_error'
  /** Android only: an unexpected native error. */
  | 'run_time_exception'
  /** 10.0: typed (Android has raised it since 7.x). */
  | 'configuration_error'
  /** 10.0: typed, and raised on both platforms (Android since 8.x; iOS new). */
  | 'authentication_in_progress'
  /** 10.0: the person dismissed the login or logout sheet. Replaces `authentication_failed` (iOS) and
   *  `authentication_error` (Android) for that case. */
  | 'user_cancelled'
  /** 10.0: the app cancelled the authorize or logout in flight with `cancel()`. */
  | 'flow_cancelled'
  /** 10.0: `revoke` got a status other than 2xx, a network failure or a timeout. Raised by the native module. */
  | 'revoke_failed';

export type ErrorCode =
  | OAuthAuthorizationErrorCode
  | OAuthTokenErrorCode
  | OIDCRegistrationErrorCode
  | AppAuthErrorCode;

export interface AppAuthError extends Error {
  /** One of the codes in `ErrorCode`, or any other `error` string the provider returned. */
  code: ErrorCode | (string & {});
  /** The underlying platform error, when there is one. Never the provider's response body: on iOS an HTTP error gives `HTTP status <code>`; on Android a token request answered with an HTTP error that is not an OAuth error response gives `HTTP status <code>`, and a reply that is not JSON gives `The response is not valid JSON`. */
  nativeError?: string;
}

/*
 * Public function signatures (implemented in src/index.ts):
 *
 *   prefetchConfiguration(config: AnyAuthConfiguration): Promise<boolean>;        // 10.0: was Promise<void>
 *   register(config: RegistrationConfiguration): Promise<RegistrationResponse>;
 *   authorize(config: CodeAuthConfiguration): Promise<AuthorizeCodeResult>;
 *   authorize(config: AuthConfiguration): Promise<AuthorizeTokenResult>;
 *   authorize(config: AnyAuthConfiguration): Promise<AuthorizeResult>;
 *   resumePendingAuthorize(config: ResumePendingAuthorizeConfiguration & { skipCodeExchange: true }): Promise<AuthorizeCodeResult | null>;
 *   resumePendingAuthorize(config?: ResumePendingAuthorizeConfiguration & { skipCodeExchange?: false }): Promise<AuthorizeTokenResult | null>;
 *   resumePendingAuthorize(config?: ResumePendingAuthorizeConfiguration): Promise<AuthorizeResult | null>;
 *   refresh(config: AnyAuthConfiguration, refreshConfig: RefreshConfiguration): Promise<RefreshResult>;
 *   revoke(config: RevokeAuthConfiguration, revokeConfig: RevokeConfiguration): Promise<void>;
 *                                                                                  // 10.0: rejects revoke_failed unless 2xx;
 *                                                                                  // http only with the flag; 10.0: native, no redirect followed
 *   logout(config: EndSessionConfiguration, logoutConfig: LogoutConfiguration): Promise<EndSessionResult>;
 *   cancel(): Promise<boolean>;                                                    // 10.0: new
 *
 *   export const SECOND_IN_MS = 1000, DEFAULT_TIMEOUT_IOS = 60, DEFAULT_TIMEOUT_ANDROID = 15;  // 10.0: typed
 */
