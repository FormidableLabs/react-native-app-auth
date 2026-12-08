package com.rnappauth.requests

import com.facebook.react.bridge.ReadableArray
import com.facebook.react.bridge.ReadableMap
import com.facebook.react.bridge.ReadableType
import com.rnappauth.protocol.ConnectionOptions

/**
 * Reads the request objects JS sends (src/requests.ts) into the data classes in Requests.kt.
 *
 * - A missing key and a `null` value mean the same: the request contract's default. That is
 *   `null` for optional values, the JS default for flags, `"basic"` for `clientAuthMethod`, and the
 *   Android default of 15 s for `connectionTimeoutSeconds`.
 * - A value of the wrong type throws [IllegalArgumentException], including a map or list entry that
 *   is not a string. So does a missing revoke `clientId` or `tokenToRevoke`, which the core needs.
 */
internal object RequestParser {
  private const val MILLIS_PER_SECOND = 1000.0

  const val DEFAULT_TIMEOUT_SECONDS = ConnectionOptions.DEFAULT_TIMEOUT_MILLIS / MILLIS_PER_SECOND
  private const val TIMEOUT_KEY = "connectionTimeoutSeconds"

  @JvmStatic
  fun parsePrefetchConfiguration(request: ReadableMap): PrefetchConfigurationRequest =
    PrefetchConfigurationRequest(
      issuer = request.optString("issuer"),
      serviceConfiguration = request.serviceConfiguration(),
      customHeaders = request.customHeaders(),
      additionalHeaders = request.optStringMap("additionalHeaders"),
      connectionTimeoutMillis = request.connectionTimeoutMillis(),
      dangerouslyAllowInsecureHttpRequests = request.flag("dangerouslyAllowInsecureHttpRequests", false),
      warmAndPrefetchChrome = request.flag("warmAndPrefetchChrome", false),
      androidAllowCustomBrowsers = request.optStringList("androidAllowCustomBrowsers"),
    )

  @JvmStatic
  fun parseRegister(request: ReadableMap): RegisterRequest =
    RegisterRequest(
      issuer = request.optString("issuer"),
      serviceConfiguration = request.serviceConfiguration(),
      customHeaders = request.customHeaders(),
      additionalHeaders = request.optStringMap("additionalHeaders"),
      connectionTimeoutMillis = request.connectionTimeoutMillis(),
      dangerouslyAllowInsecureHttpRequests = request.flag("dangerouslyAllowInsecureHttpRequests", false),
      redirectUrls = request.optStringList("redirectUrls"),
      responseTypes = request.optStringList("responseTypes"),
      grantTypes = request.optStringList("grantTypes"),
      subjectType = request.optString("subjectType"),
      tokenEndpointAuthMethod = request.optString("tokenEndpointAuthMethod"),
      additionalParameters = request.optStringMap("additionalParameters"),
    )

  @JvmStatic
  fun parseAuthorize(request: ReadableMap): AuthorizeRequest =
    AuthorizeRequest(
      issuer = request.optString("issuer"),
      serviceConfiguration = request.serviceConfiguration(),
      customHeaders = request.customHeaders(),
      additionalHeaders = request.optStringMap("additionalHeaders"),
      connectionTimeoutMillis = request.connectionTimeoutMillis(),
      dangerouslyAllowInsecureHttpRequests = request.flag("dangerouslyAllowInsecureHttpRequests", false),
      clientId = request.optString("clientId"),
      clientSecret = request.optString("clientSecret"),
      redirectUrl = request.optString("redirectUrl"),
      scopes = request.optStringList("scopes"),
      additionalParameters = request.optStringMap("additionalParameters"),
      useNonce = request.flag("useNonce", true),
      usePKCE = request.flag("usePKCE", true),
      clientAuthMethod = request.clientAuthMethod(),
      skipCodeExchange = request.flag("skipCodeExchange", false),
      androidAllowCustomBrowsers = request.optStringList("androidAllowCustomBrowsers"),
      androidTrustedWebActivity = request.flag("androidTrustedWebActivity", false),
      androidPrefersEphemeralSession = request.flag("androidPrefersEphemeralSession", false),
      androidUseAuthTab = request.flag("androidUseAuthTab", true),
    )

  @JvmStatic
  fun parseResumePendingAuthorize(request: ReadableMap): ResumePendingAuthorizeRequest =
    ResumePendingAuthorizeRequest(
      customHeaders = request.customHeaders(),
      additionalHeaders = request.optStringMap("additionalHeaders"),
      connectionTimeoutMillis = request.connectionTimeoutMillis(),
      dangerouslyAllowInsecureHttpRequests = request.flag("dangerouslyAllowInsecureHttpRequests", false),
      additionalParameters = request.optStringMap("additionalParameters"),
      clientSecret = request.optString("clientSecret"),
      clientAuthMethod = request.clientAuthMethod(),
      skipCodeExchange = request.flag("skipCodeExchange", false),
    )

  @JvmStatic
  fun parseRefresh(request: ReadableMap): RefreshRequest =
    RefreshRequest(
      issuer = request.optString("issuer"),
      serviceConfiguration = request.serviceConfiguration(),
      customHeaders = request.customHeaders(),
      additionalHeaders = request.optStringMap("additionalHeaders"),
      connectionTimeoutMillis = request.connectionTimeoutMillis(),
      dangerouslyAllowInsecureHttpRequests = request.flag("dangerouslyAllowInsecureHttpRequests", false),
      clientId = request.optString("clientId"),
      clientSecret = request.optString("clientSecret"),
      redirectUrl = request.optString("redirectUrl"),
      refreshToken = request.optString("refreshToken"),
      scopes = request.optStringList("scopes"),
      additionalParameters = request.optStringMap("additionalParameters"),
      clientAuthMethod = request.clientAuthMethod(),
      androidAllowCustomBrowsers = request.optStringList("androidAllowCustomBrowsers"),
    )

  @JvmStatic
  fun parseLogout(request: ReadableMap): LogoutRequest =
    LogoutRequest(
      issuer = request.optString("issuer"),
      serviceConfiguration = request.serviceConfiguration(),
      idToken = request.optString("idToken"),
      postLogoutRedirectUrl = request.optString("postLogoutRedirectUrl"),
      additionalParameters = request.optStringMap("additionalParameters"),
      dangerouslyAllowInsecureHttpRequests = request.flag("dangerouslyAllowInsecureHttpRequests", false),
      androidAllowCustomBrowsers = request.optStringList("androidAllowCustomBrowsers"),
      androidPrefersEphemeralSession = request.flag("androidPrefersEphemeralSession", false),
      androidUseAuthTab = request.flag("androidUseAuthTab", true),
    )

  @JvmStatic
  fun parseRevoke(request: ReadableMap): RevokeRequest =
    RevokeRequest(
      issuer = request.optString("issuer"),
      revocationEndpoint = request.optString("revocationEndpoint"),
      clientId = request.requireString("clientId"),
      clientSecret = request.optString("clientSecret"),
      tokenToRevoke = request.requireString("tokenToRevoke"),
      sendClientId = request.flag("sendClientId", false),
      includeBasicAuth = request.flag("includeBasicAuth", false),
      connectionTimeoutMillis = request.connectionTimeoutMillis(),
      dangerouslyAllowInsecureHttpRequests = request.flag("dangerouslyAllowInsecureHttpRequests", false),
    )

  private fun ReadableMap.isSet(key: String): Boolean = hasKey(key) && !isNull(key)

  private fun ReadableMap.requireType(key: String, expected: ReadableType, field: String = key) {
    val actual = getType(key)
    require(actual == expected) { "Request field $field must be a $expected, not a $actual" }
  }

  private fun ReadableMap.optString(key: String): String? =
    if (isSet(key)) {
      requireType(key, ReadableType.String)
      getString(key)
    } else {
      null
    }

  private fun ReadableMap.requireString(key: String): String =
    requireNotNull(optString(key)) { "Request field $key is missing" }

  private fun ReadableMap.optMap(key: String, field: String = key): ReadableMap? =
    if (isSet(key)) {
      requireType(key, ReadableType.Map, field)
      getMap(key)
    } else {
      null
    }

  /** A map of strings. A `null` entry is dropped; any other non-string entry is rejected. */
  private fun ReadableMap.optStringMap(key: String, field: String = key): Map<String, String>? {
    val map = optMap(key, field) ?: return null
    val result = LinkedHashMap<String, String>()
    val keys = map.keySetIterator()
    while (keys.hasNextKey()) {
      val entry = keys.nextKey()
      if (map.isNull(entry)) continue
      map.requireType(entry, ReadableType.String, "$field.$entry")
      result[entry] = map.getString(entry)!!
    }
    return result
  }

  private fun ReadableMap.optStringList(key: String): List<String>? {
    if (!isSet(key)) return null
    requireType(key, ReadableType.Array)
    val array: ReadableArray = getArray(key)!!
    return List(array.size()) { index ->
      val type = array.getType(index)
      require(type == ReadableType.String) { "Request field $key[$index] must be a String, not a $type" }
      array.getString(index)!!
    }
  }

  private fun ReadableMap.customHeaders(): CustomHeaders? {
    val headers = optMap("customHeaders") ?: return null
    return CustomHeaders(
      authorize = headers.optStringMap("authorize", "customHeaders.authorize"),
      token = headers.optStringMap("token", "customHeaders.token"),
      register = headers.optStringMap("register", "customHeaders.register"),
    )
  }

  private fun ReadableMap.serviceConfiguration(): ServiceConfigurationRequest? {
    val configuration = optMap("serviceConfiguration") ?: return null
    return ServiceConfigurationRequest(
      authorizationEndpoint = configuration.optString("authorizationEndpoint"),
      tokenEndpoint = configuration.optString("tokenEndpoint"),
      registrationEndpoint = configuration.optString("registrationEndpoint"),
      endSessionEndpoint = configuration.optString("endSessionEndpoint"),
    )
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
    if (isSet(TIMEOUT_KEY)) {
      requireType(TIMEOUT_KEY, ReadableType.Number)
      getDouble(TIMEOUT_KEY) * MILLIS_PER_SECOND
    } else {
      DEFAULT_TIMEOUT_SECONDS * MILLIS_PER_SECOND
    }
}
