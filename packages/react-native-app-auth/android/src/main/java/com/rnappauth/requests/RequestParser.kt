package com.rnappauth.requests

import com.facebook.react.bridge.ReadableArray
import com.facebook.react.bridge.ReadableMap
import com.facebook.react.bridge.ReadableType

/**
 * Reads the request objects JS sends (src/requests.ts) into the data classes in Requests.kt.
 *
 * - A missing key and a `null` value mean the same: the request contract's default. That is `null`
 *   for optional values, the JS default for flags, and `"basic"` for `clientAuthMethod`.
 * - `connectionTimeoutSeconds` keeps the values 9.x sent: absent means the Android default of 15 s,
 *   `null` means 0 ms (9.x computed `null * 1000`), and a number is converted from seconds.
 * - A value of the wrong type throws [IllegalArgumentException].
 */
object RequestParser {
  const val DEFAULT_TIMEOUT_SECONDS = 15.0

  private const val MILLIS_PER_SECOND = 1000.0
  private const val TIMEOUT_KEY = "connectionTimeoutSeconds"

  @JvmStatic
  fun parsePrefetchConfiguration(request: ReadableMap): PrefetchConfigurationRequest =
    PrefetchConfigurationRequest(
      issuer = request.optString("issuer"),
      serviceConfiguration = request.optMap("serviceConfiguration"),
      customHeaders = request.optMap("customHeaders"),
      additionalHeaders = request.optMap("additionalHeaders"),
      connectionTimeoutMillis = request.connectionTimeoutMillis(),
      dangerouslyAllowInsecureHttpRequests = request.flag("dangerouslyAllowInsecureHttpRequests", false),
      warmAndPrefetchChrome = request.flag("warmAndPrefetchChrome", false),
    )

  @JvmStatic
  fun parseRegister(request: ReadableMap): RegisterRequest =
    RegisterRequest(
      issuer = request.optString("issuer"),
      serviceConfiguration = request.optMap("serviceConfiguration"),
      customHeaders = request.optMap("customHeaders"),
      additionalHeaders = request.optMap("additionalHeaders"),
      connectionTimeoutMillis = request.connectionTimeoutMillis(),
      dangerouslyAllowInsecureHttpRequests = request.flag("dangerouslyAllowInsecureHttpRequests", false),
      redirectUrls = request.optArray("redirectUrls"),
      responseTypes = request.optArray("responseTypes"),
      grantTypes = request.optArray("grantTypes"),
      subjectType = request.optString("subjectType"),
      tokenEndpointAuthMethod = request.optString("tokenEndpointAuthMethod"),
      additionalParameters = request.optMap("additionalParameters"),
    )

  @JvmStatic
  fun parseAuthorize(request: ReadableMap): AuthorizeRequest =
    AuthorizeRequest(
      issuer = request.optString("issuer"),
      serviceConfiguration = request.optMap("serviceConfiguration"),
      customHeaders = request.optMap("customHeaders"),
      additionalHeaders = request.optMap("additionalHeaders"),
      connectionTimeoutMillis = request.connectionTimeoutMillis(),
      dangerouslyAllowInsecureHttpRequests = request.flag("dangerouslyAllowInsecureHttpRequests", false),
      clientId = request.optString("clientId"),
      clientSecret = request.optString("clientSecret"),
      redirectUrl = request.optString("redirectUrl"),
      scopes = request.optArray("scopes"),
      additionalParameters = request.optMap("additionalParameters"),
      useNonce = request.flag("useNonce", true),
      usePKCE = request.flag("usePKCE", true),
      clientAuthMethod = request.clientAuthMethod(),
      skipCodeExchange = request.flag("skipCodeExchange", false),
      androidAllowCustomBrowsers = request.optArray("androidAllowCustomBrowsers"),
      androidTrustedWebActivity = request.flag("androidTrustedWebActivity", false),
      androidPrefersEphemeralSession = request.flag("androidPrefersEphemeralSession", false),
      androidUseAuthTab = request.flag("androidUseAuthTab", false),
    )

  @JvmStatic
  fun parseResumePendingAuthorize(request: ReadableMap): ResumePendingAuthorizeRequest =
    ResumePendingAuthorizeRequest(
      customHeaders = request.optMap("customHeaders"),
      additionalHeaders = request.optMap("additionalHeaders"),
      connectionTimeoutMillis = request.connectionTimeoutMillis(),
      dangerouslyAllowInsecureHttpRequests = request.flag("dangerouslyAllowInsecureHttpRequests", false),
      additionalParameters = request.optMap("additionalParameters"),
      clientSecret = request.optString("clientSecret"),
      clientAuthMethod = request.clientAuthMethod(),
      skipCodeExchange = request.flag("skipCodeExchange", false),
    )

  @JvmStatic
  fun parseRefresh(request: ReadableMap): RefreshRequest =
    RefreshRequest(
      issuer = request.optString("issuer"),
      serviceConfiguration = request.optMap("serviceConfiguration"),
      customHeaders = request.optMap("customHeaders"),
      additionalHeaders = request.optMap("additionalHeaders"),
      connectionTimeoutMillis = request.connectionTimeoutMillis(),
      dangerouslyAllowInsecureHttpRequests = request.flag("dangerouslyAllowInsecureHttpRequests", false),
      clientId = request.optString("clientId"),
      clientSecret = request.optString("clientSecret"),
      redirectUrl = request.optString("redirectUrl"),
      refreshToken = request.optString("refreshToken"),
      scopes = request.optArray("scopes"),
      additionalParameters = request.optMap("additionalParameters"),
      clientAuthMethod = request.clientAuthMethod(),
      androidAllowCustomBrowsers = request.optArray("androidAllowCustomBrowsers"),
    )

  @JvmStatic
  fun parseLogout(request: ReadableMap): LogoutRequest =
    LogoutRequest(
      issuer = request.optString("issuer"),
      serviceConfiguration = request.optMap("serviceConfiguration"),
      idToken = request.optString("idToken"),
      postLogoutRedirectUrl = request.optString("postLogoutRedirectUrl"),
      additionalParameters = request.optMap("additionalParameters"),
      dangerouslyAllowInsecureHttpRequests = request.flag("dangerouslyAllowInsecureHttpRequests", false),
      androidAllowCustomBrowsers = request.optArray("androidAllowCustomBrowsers"),
      androidPrefersEphemeralSession = request.flag("androidPrefersEphemeralSession", false),
      androidUseAuthTab = request.flag("androidUseAuthTab", false),
    )

  private fun ReadableMap.isSet(key: String): Boolean = hasKey(key) && !isNull(key)

  private fun ReadableMap.requireType(key: String, expected: ReadableType) {
    val actual = getType(key)
    require(actual == expected) { "Request field $key must be a $expected, not a $actual" }
  }

  private fun ReadableMap.optString(key: String): String? =
    if (isSet(key)) {
      requireType(key, ReadableType.String)
      getString(key)
    } else {
      null
    }

  private fun ReadableMap.optMap(key: String): ReadableMap? =
    if (isSet(key)) {
      requireType(key, ReadableType.Map)
      getMap(key)
    } else {
      null
    }

  private fun ReadableMap.optArray(key: String): ReadableArray? =
    if (isSet(key)) {
      requireType(key, ReadableType.Array)
      getArray(key)
    } else {
      null
    }

  private fun ReadableMap.flag(key: String, default: Boolean): Boolean =
    if (isSet(key)) {
      requireType(key, ReadableType.Boolean)
      getBoolean(key)
    } else {
      default
    }

  private fun ReadableMap.clientAuthMethod(): String = optString("clientAuthMethod") ?: "basic"

  private fun ReadableMap.connectionTimeoutMillis(): Double =
    when {
      !hasKey(TIMEOUT_KEY) -> DEFAULT_TIMEOUT_SECONDS * MILLIS_PER_SECOND
      isNull(TIMEOUT_KEY) -> 0.0
      else -> {
        requireType(TIMEOUT_KEY, ReadableType.Number)
        getDouble(TIMEOUT_KEY) * MILLIS_PER_SECOND
      }
    }
}
