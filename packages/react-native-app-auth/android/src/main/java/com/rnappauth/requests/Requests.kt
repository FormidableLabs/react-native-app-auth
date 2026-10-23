package com.rnappauth.requests

import com.facebook.react.bridge.ReadableArray
import com.facebook.react.bridge.ReadableMap

// The request objects JS sends (src/requests.ts), as Android reads them. Maps and arrays stay
// ReadableMap and ReadableArray, the types LegacyRNAppAuthModule takes. Timeouts are milliseconds.
// Keys only iOS reads are not kept.

data class PrefetchConfigurationRequest(
  val issuer: String?,
  val serviceConfiguration: ReadableMap?,
  val customHeaders: ReadableMap?,
  val additionalHeaders: ReadableMap?,
  val connectionTimeoutMillis: Double,
  val dangerouslyAllowInsecureHttpRequests: Boolean,
  val warmAndPrefetchChrome: Boolean,
)

data class RegisterRequest(
  val issuer: String?,
  val serviceConfiguration: ReadableMap?,
  val customHeaders: ReadableMap?,
  val additionalHeaders: ReadableMap?,
  val connectionTimeoutMillis: Double,
  val dangerouslyAllowInsecureHttpRequests: Boolean,
  val redirectUrls: ReadableArray?,
  val responseTypes: ReadableArray?,
  val grantTypes: ReadableArray?,
  val subjectType: String?,
  val tokenEndpointAuthMethod: String?,
  val additionalParameters: ReadableMap?,
)

data class AuthorizeRequest(
  val issuer: String?,
  val serviceConfiguration: ReadableMap?,
  val customHeaders: ReadableMap?,
  val additionalHeaders: ReadableMap?,
  val connectionTimeoutMillis: Double,
  val dangerouslyAllowInsecureHttpRequests: Boolean,
  val clientId: String?,
  val clientSecret: String?,
  val redirectUrl: String?,
  val scopes: ReadableArray?,
  val additionalParameters: ReadableMap?,
  val useNonce: Boolean,
  val usePKCE: Boolean,
  val clientAuthMethod: String,
  val skipCodeExchange: Boolean,
  val androidAllowCustomBrowsers: ReadableArray?,
  val androidTrustedWebActivity: Boolean,
  val androidPrefersEphemeralSession: Boolean,
  val androidUseAuthTab: Boolean,
)

data class ResumePendingAuthorizeRequest(
  val customHeaders: ReadableMap?,
  val additionalHeaders: ReadableMap?,
  val connectionTimeoutMillis: Double,
  val dangerouslyAllowInsecureHttpRequests: Boolean,
  val additionalParameters: ReadableMap?,
  val clientSecret: String?,
  val clientAuthMethod: String,
  val skipCodeExchange: Boolean,
)

data class RefreshRequest(
  val issuer: String?,
  val serviceConfiguration: ReadableMap?,
  val customHeaders: ReadableMap?,
  val additionalHeaders: ReadableMap?,
  val connectionTimeoutMillis: Double,
  val dangerouslyAllowInsecureHttpRequests: Boolean,
  val clientId: String?,
  val clientSecret: String?,
  val redirectUrl: String?,
  val refreshToken: String?,
  val scopes: ReadableArray?,
  val additionalParameters: ReadableMap?,
  val clientAuthMethod: String,
  val androidAllowCustomBrowsers: ReadableArray?,
)

data class LogoutRequest(
  val issuer: String?,
  val serviceConfiguration: ReadableMap?,
  val idToken: String?,
  val postLogoutRedirectUrl: String?,
  val additionalParameters: ReadableMap?,
  val dangerouslyAllowInsecureHttpRequests: Boolean,
  val androidAllowCustomBrowsers: ReadableArray?,
  val androidPrefersEphemeralSession: Boolean,
  val androidUseAuthTab: Boolean,
)
