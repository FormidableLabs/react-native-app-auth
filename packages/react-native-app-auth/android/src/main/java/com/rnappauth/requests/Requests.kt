package com.rnappauth.requests

// The request objects JS sends (src/requests.ts), as Android reads them, in plain Kotlin types so
// the code that uses them runs in JVM tests. Each call gets its own immutable request: nothing a
// call sends outlives it or reaches another call (I6). Timeouts are milliseconds. Keys only iOS
// reads are not kept.

/** Endpoints passed instead of discovery. Missing required endpoints are rejected when used. */
internal data class ServiceConfigurationRequest(
  val authorizationEndpoint: String?,
  val tokenEndpoint: String?,
  val registrationEndpoint: String?,
  val endSessionEndpoint: String?,
)

/** `customHeaders`: headers per endpoint. */
internal data class CustomHeaders(
  val authorize: Map<String, String>?,
  val token: Map<String, String>?,
  val register: Map<String, String>?,
)

internal data class PrefetchConfigurationRequest(
  val issuer: String?,
  val serviceConfiguration: ServiceConfigurationRequest?,
  val customHeaders: CustomHeaders?,
  val additionalHeaders: Map<String, String>?,
  val connectionTimeoutMillis: Double,
  val dangerouslyAllowInsecureHttpRequests: Boolean,
  val warmAndPrefetchChrome: Boolean,
  val androidAllowCustomBrowsers: List<String>?,
)

internal data class RegisterRequest(
  val issuer: String?,
  val serviceConfiguration: ServiceConfigurationRequest?,
  val customHeaders: CustomHeaders?,
  val additionalHeaders: Map<String, String>?,
  val connectionTimeoutMillis: Double,
  val dangerouslyAllowInsecureHttpRequests: Boolean,
  val redirectUrls: List<String>?,
  val responseTypes: List<String>?,
  val grantTypes: List<String>?,
  val subjectType: String?,
  val tokenEndpointAuthMethod: String?,
  val additionalParameters: Map<String, String>?,
)

internal data class AuthorizeRequest(
  val issuer: String?,
  val serviceConfiguration: ServiceConfigurationRequest?,
  val customHeaders: CustomHeaders?,
  val additionalHeaders: Map<String, String>?,
  val connectionTimeoutMillis: Double,
  val dangerouslyAllowInsecureHttpRequests: Boolean,
  val clientId: String?,
  val clientSecret: String?,
  val redirectUrl: String?,
  val scopes: List<String>?,
  val additionalParameters: Map<String, String>?,
  val useNonce: Boolean,
  val usePKCE: Boolean,
  val clientAuthMethod: String,
  val skipCodeExchange: Boolean,
  val androidAllowCustomBrowsers: List<String>?,
  val androidTrustedWebActivity: Boolean,
  val androidPrefersEphemeralSession: Boolean,
  val androidUseAuthTab: Boolean,
)

internal data class ResumePendingAuthorizeRequest(
  val customHeaders: CustomHeaders?,
  val additionalHeaders: Map<String, String>?,
  val connectionTimeoutMillis: Double,
  val dangerouslyAllowInsecureHttpRequests: Boolean,
  val additionalParameters: Map<String, String>?,
  val clientSecret: String?,
  val clientAuthMethod: String,
  val skipCodeExchange: Boolean,
)

internal data class RefreshRequest(
  val issuer: String?,
  val serviceConfiguration: ServiceConfigurationRequest?,
  val customHeaders: CustomHeaders?,
  val additionalHeaders: Map<String, String>?,
  val connectionTimeoutMillis: Double,
  val dangerouslyAllowInsecureHttpRequests: Boolean,
  val clientId: String?,
  val clientSecret: String?,
  val redirectUrl: String?,
  val refreshToken: String?,
  val scopes: List<String>?,
  val additionalParameters: Map<String, String>?,
  val clientAuthMethod: String,
  val androidAllowCustomBrowsers: List<String>?,
)

internal data class LogoutRequest(
  val issuer: String?,
  val serviceConfiguration: ServiceConfigurationRequest?,
  val idToken: String?,
  val postLogoutRedirectUrl: String?,
  val additionalParameters: Map<String, String>?,
  val dangerouslyAllowInsecureHttpRequests: Boolean,
  val androidAllowCustomBrowsers: List<String>?,
  val androidPrefersEphemeralSession: Boolean,
  val androidUseAuthTab: Boolean,
)

/**
 * Token revocation (RFC 7009). JS resolves the endpoint choice and the timeout: it sends
 * [revocationEndpoint] when the app set one, otherwise [issuer], and always a timeout.
 * [clientSecret] is sent only with [includeBasicAuth].
 */
internal data class RevokeRequest(
  val issuer: String?,
  val revocationEndpoint: String?,
  val clientId: String,
  val clientSecret: String?,
  val tokenToRevoke: String,
  val sendClientId: Boolean,
  val includeBasicAuth: Boolean,
  val connectionTimeoutMillis: Double,
  val dangerouslyAllowInsecureHttpRequests: Boolean,
)
