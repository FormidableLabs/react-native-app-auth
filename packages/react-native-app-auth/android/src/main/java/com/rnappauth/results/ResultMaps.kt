package com.rnappauth.results

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

// The result maps each spec method resolves with, built from plain fields so they run in JVM tests.
// They follow the 10.0 column of test-fixtures/result-shapes.json: an absent value omits its
// key, `scopes` is always a list, parameter maps are always present and flat (string to string).

/** The fields of an AppAuth TokenResponse. Expiration is epoch milliseconds, as AppAuth stores it. */
internal data class TokenFields(
  val accessToken: String?,
  val accessTokenExpirationTime: Long?,
  val idToken: String?,
  val refreshToken: String?,
  val tokenType: String?,
  val additionalParameters: Map<String, String>?,
)

/** The fields of an AppAuth AuthorizationResponse and of the request it answers. */
internal data class AuthorizationFields(
  val authorizationCode: String?,
  val state: String?,
  val scope: String?,
  val accessToken: String?,
  val accessTokenExpirationTime: Long?,
  val idToken: String?,
  val tokenType: String?,
  val additionalParameters: Map<String, String>?,
  val codeVerifier: String?,
  val nonce: String?,
)

/** The fields of an AppAuth RegistrationResponse. The two dates are epoch seconds (RFC 7591). */
internal data class RegistrationFields(
  val clientId: String?,
  val clientIdIssuedAt: Long?,
  val clientSecret: String?,
  val clientSecretExpiresAt: Long?,
  val registrationAccessToken: String?,
  val registrationClientUri: String?,
  val tokenEndpointAuthMethod: String?,
  val additionalParameters: Map<String, String>?,
)

/** The fields of an AppAuth EndSessionResponse and of its request. */
internal data class EndSessionFields(
  val state: String?,
  val idTokenHint: String?,
  val postLogoutRedirectUri: String?,
)

internal object ResultMaps {
  /** `authorize` with the code exchanged: result-shapes "authorize(full exchange)". */
  fun authorizeTokens(token: TokenFields, authorization: AuthorizationFields): Map<String, Any> =
    buildMap {
      putIfPresent("accessToken", token.accessToken)
      putIfPresent("accessTokenExpirationDate", token.accessTokenExpirationTime?.let(::formatMillis))
      put("authorizeAdditionalParameters", flat(authorization.additionalParameters))
      put("tokenAdditionalParameters", flat(token.additionalParameters))
      putIfPresent("idToken", token.idToken)
      putIfPresent("refreshToken", token.refreshToken)
      putIfPresent("tokenType", token.tokenType)
      put("scopes", scopes(authorization.scope))
    }

  /** `authorize` with skipCodeExchange: result-shapes "authorize(skipCodeExchange)" (V1, V2). */
  fun authorizeCode(authorization: AuthorizationFields): Map<String, Any> =
    buildMap {
      putIfPresent("authorizationCode", authorization.authorizationCode)
      putIfPresent("state", authorization.state)
      put("scopes", scopes(authorization.scope))
      put("additionalParameters", flat(authorization.additionalParameters))
      if (!authorization.codeVerifier.isNullOrEmpty()) put("codeVerifier", authorization.codeVerifier)
      if (!authorization.nonce.isNullOrEmpty()) put("nonce", authorization.nonce)
      putIfPresent("accessToken", authorization.accessToken)
      putIfPresent("accessTokenExpirationDate", authorization.accessTokenExpirationTime?.let(::formatMillis))
      putIfPresent("idToken", authorization.idToken)
      putIfPresent("tokenType", authorization.tokenType)
    }

  /** `refresh`: no scopes; callers keep the ones they had. */
  fun refresh(token: TokenFields): Map<String, Any> =
    buildMap {
      putIfPresent("accessToken", token.accessToken)
      putIfPresent("accessTokenExpirationDate", token.accessTokenExpirationTime?.let(::formatMillis))
      put("additionalParameters", flat(token.additionalParameters))
      putIfPresent("idToken", token.idToken)
      putIfPresent("refreshToken", token.refreshToken)
      putIfPresent("tokenType", token.tokenType)
    }

  /** `registerClient` (#1131: the dates are seconds; a secret that never expires (0) has no date). */
  fun register(registration: RegistrationFields): Map<String, Any> =
    buildMap {
      putIfPresent("clientId", registration.clientId)
      put("additionalParameters", flat(registration.additionalParameters))
      putIfPresent("clientIdIssuedAt", registration.clientIdIssuedAt?.let(::formatSeconds))
      putIfPresent("clientSecret", registration.clientSecret)
      putIfPresent(
        "clientSecretExpiresAt",
        registration.clientSecretExpiresAt?.takeIf { it != 0L }?.let(::formatSeconds),
      )
      putIfPresent("registrationAccessToken", registration.registrationAccessToken)
      putIfPresent("registrationClientUri", registration.registrationClientUri)
      putIfPresent("tokenEndpointAuthMethod", registration.tokenEndpointAuthMethod)
    }

  /** `logout`. */
  fun endSession(endSession: EndSessionFields): Map<String, Any> =
    buildMap {
      putIfPresent("state", endSession.state)
      putIfPresent("idTokenHint", endSession.idTokenHint)
      putIfPresent("postLogoutRedirectUri", endSession.postLogoutRedirectUri)
    }

  /** The scope string split on single spaces, as 9.x did (Java's split drops trailing empties). */
  fun scopes(scope: String?): List<String> =
    if (scope.isNullOrEmpty()) emptyList() else scope.split(" ").dropLastWhile { it.isEmpty() }

  /** `yyyy-MM-dd'T'HH:mm:ss'Z'` in UTC, the format both platforms use. */
  fun formatMillis(epochMillis: Long): String =
    SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
      .apply { timeZone = TimeZone.getTimeZone("UTC") }
      .format(Date(epochMillis))

  fun formatSeconds(epochSeconds: Long): String = formatMillis(epochSeconds * 1000)

  private fun flat(parameters: Map<String, String>?): Map<String, String> = LinkedHashMap(parameters.orEmpty())

  private fun MutableMap<String, Any>.putIfPresent(key: String, value: String?) {
    if (value != null) put(key, value)
  }
}
