package com.rnappauth.requests

import com.facebook.react.bridge.JavaOnlyArray
import com.facebook.react.bridge.JavaOnlyMap
import com.facebook.react.bridge.ReadableMap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class RequestParserTest {
  private val serviceConfiguration =
    JavaOnlyMap.of(
      "authorizationEndpoint", "https://issuer.example/authorize",
      "tokenEndpoint", "https://issuer.example/token",
    )
  private val customHeaders =
    JavaOnlyMap.of(
      "authorize", JavaOnlyMap.of("X-Authorize", "a"),
      "token", JavaOnlyMap.of("X-Token", "t"),
      "register", JavaOnlyMap.of("X-Register", "r"),
    )
  private val additionalHeaders = JavaOnlyMap.of("X-Every-Request", "e")
  private val additionalParameters = JavaOnlyMap.of("audience", "api", "prompt", "login")
  private val scopes = JavaOnlyArray.of("openid", "profile")
  private val browsers = JavaOnlyArray.of("chrome", "samsungCustomTab")

  // The same values as plain Kotlin types, as the parser returns them.
  private val parsedServiceConfiguration =
    ServiceConfigurationRequest(
      authorizationEndpoint = "https://issuer.example/authorize",
      tokenEndpoint = "https://issuer.example/token",
      registrationEndpoint = null,
      endSessionEndpoint = null,
    )
  private val parsedCustomHeaders =
    CustomHeaders(
      authorize = mapOf("X-Authorize" to "a"),
      token = mapOf("X-Token" to "t"),
      register = mapOf("X-Register" to "r"),
    )
  private val parsedAdditionalHeaders = mapOf("X-Every-Request" to "e")
  private val parsedAdditionalParameters = mapOf("audience" to "api", "prompt" to "login")
  private val parsedScopes = listOf("openid", "profile")
  private val parsedBrowsers = listOf("chrome", "samsungCustomTab")

  // Every key the JS adapter can send for authorize, with non-default values.
  private fun fullAuthorizeRequest(): JavaOnlyMap =
    JavaOnlyMap.of(
      "issuer", "https://issuer.example",
      "serviceConfiguration", serviceConfiguration,
      "customHeaders", customHeaders,
      "additionalHeaders", additionalHeaders,
      "connectionTimeoutSeconds", 7,
      "dangerouslyAllowInsecureHttpRequests", true,
      "clientId", "client-id",
      "clientSecret", "client-secret",
      "redirectUrl", "com.example.app:/oauthredirect",
      "scopes", scopes,
      "additionalParameters", additionalParameters,
      "useNonce", false,
      "usePKCE", false,
      "clientAuthMethod", "post",
      "skipCodeExchange", true,
      "iosCustomBrowser", "safari",
      "iosPrefersEphemeralSession", true,
      "androidAllowCustomBrowsers", browsers,
      "androidTrustedWebActivity", true,
      "androidPrefersEphemeralSession", true,
      // The default is on, so "everything set" turns it off.
      "androidUseAuthTab", false,
    )

  @Test
  fun authorizeReadsEveryAndroidKey() {
    val parsed = RequestParser.parseAuthorize(fullAuthorizeRequest())

    assertEquals("https://issuer.example", parsed.issuer)
    assertEquals(parsedServiceConfiguration, parsed.serviceConfiguration)
    assertEquals(parsedCustomHeaders, parsed.customHeaders)
    assertEquals(parsedAdditionalHeaders, parsed.additionalHeaders)
    assertEquals(7000.0, parsed.connectionTimeoutMillis, 0.0)
    assertTrue(parsed.dangerouslyAllowInsecureHttpRequests)
    assertEquals("client-id", parsed.clientId)
    assertEquals("client-secret", parsed.clientSecret)
    assertEquals("com.example.app:/oauthredirect", parsed.redirectUrl)
    assertEquals(parsedScopes, parsed.scopes)
    assertEquals(parsedAdditionalParameters, parsed.additionalParameters)
    assertFalse(parsed.useNonce)
    assertFalse(parsed.usePKCE)
    assertEquals("post", parsed.clientAuthMethod)
    assertTrue(parsed.skipCodeExchange)
    assertEquals(parsedBrowsers, parsed.androidAllowCustomBrowsers)
    assertTrue(parsed.androidTrustedWebActivity)
    assertTrue(parsed.androidPrefersEphemeralSession)
    assertFalse(parsed.androidUseAuthTab)
  }

  @Test
  fun authorizeAppliesTheContractDefaultsToAbsentKeys() {
    val parsed =
      RequestParser.parseAuthorize(
        JavaOnlyMap.of(
          "issuer", "https://issuer.example",
          "clientId", "client-id",
          "redirectUrl", "com.example.app:/oauthredirect",
          "scopes", scopes,
        ),
      )

    assertEquals(RequestDefaults.timeoutMillis, parsed.connectionTimeoutMillis, 0.0)
    assertFalse(parsed.dangerouslyAllowInsecureHttpRequests)
    assertTrue(parsed.useNonce)
    assertTrue(parsed.usePKCE)
    assertEquals("basic", parsed.clientAuthMethod)
    assertFalse(parsed.skipCodeExchange)
    assertFalse(parsed.androidTrustedWebActivity)
    assertFalse(parsed.androidPrefersEphemeralSession)
    assertTrue(parsed.androidUseAuthTab)
    assertNull(parsed.serviceConfiguration)
    assertNull(parsed.customHeaders)
    assertNull(parsed.additionalHeaders)
    assertNull(parsed.clientSecret)
    assertNull(parsed.additionalParameters)
    assertNull(parsed.androidAllowCustomBrowsers)
  }

  @Test
  fun timeoutsAreSecondsAndBecomeMilliseconds() {
    val cases = listOf(7 to 7000.0, 0 to 0.0, 1.5 to 1500.0, 60 to 60000.0)
    for ((seconds, millis) in cases) {
      val request = JavaOnlyMap.of("connectionTimeoutSeconds", seconds)
      for (parsed in timeoutsOfEveryRequest(request)) {
        assertEquals("$seconds s", millis, parsed, 0.0)
      }
    }
  }

  @Test
  fun absentTimeoutIsTheAndroidDefault() {
    assertEquals(RequestDefaults.timeoutSeconds, RequestParser.DEFAULT_TIMEOUT_SECONDS, 0.0)
    for (parsed in timeoutsOfEveryRequest(JavaOnlyMap())) {
      assertEquals(RequestDefaults.timeoutMillis, parsed, 0.0)
    }
  }

  @Test
  fun nullTimeoutMeansAbsentAndTakesTheDefault() {
    // 10.0: 9.x sent null * 1000 = 0 ms here.
    val request = JavaOnlyMap().apply { putNull("connectionTimeoutSeconds") }
    for (parsed in timeoutsOfEveryRequest(request)) {
      assertEquals(RequestDefaults.timeoutMillis, parsed, 0.0)
    }
  }

  @Test
  fun nullAndAbsentMeanTheSameForEveryOtherKey() {
    val keys =
      listOf(
        "issuer", "serviceConfiguration", "customHeaders", "additionalHeaders",
        "dangerouslyAllowInsecureHttpRequests", "clientId", "clientSecret", "redirectUrl", "scopes",
        "additionalParameters", "useNonce", "usePKCE", "clientAuthMethod", "skipCodeExchange",
        "androidAllowCustomBrowsers", "androidTrustedWebActivity", "androidPrefersEphemeralSession",
        "androidUseAuthTab", "refreshToken", "idToken", "postLogoutRedirectUrl", "redirectUrls",
        "responseTypes", "grantTypes", "subjectType", "tokenEndpointAuthMethod",
        "warmAndPrefetchChrome",
      )
    val absent = JavaOnlyMap()
    val nulls = JavaOnlyMap().apply { keys.forEach { putNull(it) } }

    assertEquals(RequestParser.parseAuthorize(absent), RequestParser.parseAuthorize(nulls))
    assertEquals(RequestParser.parseRefresh(absent), RequestParser.parseRefresh(nulls))
    assertEquals(RequestParser.parseRegister(absent), RequestParser.parseRegister(nulls))
    assertEquals(RequestParser.parseLogout(absent), RequestParser.parseLogout(nulls))
    assertEquals(
      RequestParser.parsePrefetchConfiguration(absent),
      RequestParser.parsePrefetchConfiguration(nulls),
    )
    assertEquals(
      RequestParser.parseResumePendingAuthorize(absent),
      RequestParser.parseResumePendingAuthorize(nulls),
    )
    assertEquals("basic", RequestParser.parseAuthorize(nulls).clientAuthMethod)
    assertTrue(RequestParser.parseAuthorize(nulls).usePKCE)
  }

  @Test
  fun headerMapsArePerEndpointAndCopied() {
    val request = JavaOnlyMap.of("customHeaders", customHeaders, "additionalHeaders", additionalHeaders)

    for (parsed in listOf(
      RequestParser.parseAuthorize(request).customHeaders,
      RequestParser.parseRefresh(request).customHeaders,
      RequestParser.parseRegister(request).customHeaders,
      RequestParser.parsePrefetchConfiguration(request).customHeaders,
      RequestParser.parseResumePendingAuthorize(request).customHeaders,
    )) {
      assertEquals(parsedCustomHeaders, parsed)
    }
    assertEquals(parsedAdditionalHeaders, RequestParser.parseAuthorize(request).additionalHeaders)
    assertEquals(parsedAdditionalHeaders, RequestParser.parseRefresh(request).additionalHeaders)

    // The parsed request owns its values: changing the sent map afterwards changes nothing (I6).
    val parsed = RequestParser.parseAuthorize(request)
    additionalHeaders.putString("X-Every-Request", "changed")
    assertEquals(parsedAdditionalHeaders, parsed.additionalHeaders)
  }

  @Test
  fun customHeadersMayNameSomeEndpointsOnly() {
    val parsed = RequestParser.parseAuthorize(JavaOnlyMap.of("customHeaders", JavaOnlyMap.of("token", JavaOnlyMap.of("X-Token", "t"))))
    assertEquals(CustomHeaders(authorize = null, token = mapOf("X-Token" to "t"), register = null), parsed.customHeaders)
  }

  @Test
  fun browserListsKeepUnknownNamesAndEmptyLists() {
    // Unknown names pass through: BrowserAllowList skips them, as 9.x did.
    val listed = JavaOnlyArray.of("chrome", "chromeCustomTab", "firefox", "unknown-browser")
    val request = JavaOnlyMap.of("androidAllowCustomBrowsers", listed)
    val expected = listOf("chrome", "chromeCustomTab", "firefox", "unknown-browser")
    assertEquals(expected, RequestParser.parseAuthorize(request).androidAllowCustomBrowsers)
    assertEquals(expected, RequestParser.parseRefresh(request).androidAllowCustomBrowsers)
    assertEquals(expected, RequestParser.parseLogout(request).androidAllowCustomBrowsers)

    val empty = JavaOnlyMap.of("androidAllowCustomBrowsers", JavaOnlyArray())
    assertEquals(emptyList<String>(), RequestParser.parseAuthorize(empty).androidAllowCustomBrowsers)
  }

  @Test
  fun nullEntriesInStringMapsAreDropped() {
    val parameters = JavaOnlyMap.of("audience", "api").apply { putNull("prompt") }
    val parsed = RequestParser.parseAuthorize(JavaOnlyMap.of("additionalParameters", parameters))
    assertEquals(mapOf("audience" to "api"), parsed.additionalParameters)
  }

  @Test
  fun entriesThatAreNotStringsAreRejected() {
    // 9.x read these with ReadableMap.getString and failed with an unchecked exception.
    val cases =
      listOf(
        JavaOnlyMap.of("additionalParameters", JavaOnlyMap.of("max_age", 300)) to "additionalParameters.max_age",
        JavaOnlyMap.of("additionalHeaders", JavaOnlyMap.of("X-Count", 1)) to "additionalHeaders.X-Count",
        JavaOnlyMap.of("customHeaders", JavaOnlyMap.of("token", JavaOnlyMap.of("X-On", true))) to "customHeaders.token.X-On",
        JavaOnlyMap.of("customHeaders", JavaOnlyMap.of("token", "X-Token: t")) to "customHeaders.token",
        JavaOnlyMap.of("scopes", JavaOnlyArray.of("openid", 7)) to "scopes[1]",
        JavaOnlyMap.of("serviceConfiguration", JavaOnlyMap.of("tokenEndpoint", 7)) to "tokenEndpoint",
      )
    for ((request, field) in cases) {
      val error = assertThrows(IllegalArgumentException::class.java) { RequestParser.parseAuthorize(request) }
      assertTrue(error.message, error.message!!.startsWith("Request field $field must be a "))
    }
  }

  @Test
  fun prefetchReadsEveryAndroidKey() {
    val parsed =
      RequestParser.parsePrefetchConfiguration(
        JavaOnlyMap.of(
          "issuer", "https://issuer.example",
          "serviceConfiguration", serviceConfiguration,
          "customHeaders", customHeaders,
          "additionalHeaders", additionalHeaders,
          "connectionTimeoutSeconds", 30,
          "dangerouslyAllowInsecureHttpRequests", true,
          "warmAndPrefetchChrome", true,
          "androidAllowCustomBrowsers", JavaOnlyArray.of("chrome", "samsungCustomTab"),
        ),
      )

    assertEquals(
      PrefetchConfigurationRequest(
        issuer = "https://issuer.example",
        serviceConfiguration = parsedServiceConfiguration,
        customHeaders = parsedCustomHeaders,
        additionalHeaders = parsedAdditionalHeaders,
        connectionTimeoutMillis = 30000.0,
        dangerouslyAllowInsecureHttpRequests = true,
        warmAndPrefetchChrome = true,
        androidAllowCustomBrowsers = listOf("chrome", "samsungCustomTab"),
      ),
      parsed,
    )
  }

  @Test
  fun registerReadsEveryAndroidKey() {
    val redirectUrls = JavaOnlyArray.of("com.example.app:/oauthredirect")
    val responseTypes = JavaOnlyArray.of("code")
    val grantTypes = JavaOnlyArray.of("authorization_code", "refresh_token")
    val parsed =
      RequestParser.parseRegister(
        JavaOnlyMap.of(
          "issuer", "https://issuer.example",
          "serviceConfiguration", serviceConfiguration,
          "customHeaders", customHeaders,
          "additionalHeaders", additionalHeaders,
          "connectionTimeoutSeconds", 5,
          "dangerouslyAllowInsecureHttpRequests", true,
          "redirectUrls", redirectUrls,
          "responseTypes", responseTypes,
          "grantTypes", grantTypes,
          "subjectType", "public",
          "tokenEndpointAuthMethod", "client_secret_post",
          "additionalParameters", additionalParameters,
        ),
      )

    assertEquals(
      RegisterRequest(
        issuer = "https://issuer.example",
        serviceConfiguration = parsedServiceConfiguration,
        customHeaders = parsedCustomHeaders,
        additionalHeaders = parsedAdditionalHeaders,
        connectionTimeoutMillis = 5000.0,
        dangerouslyAllowInsecureHttpRequests = true,
        redirectUrls = listOf("com.example.app:/oauthredirect"),
        responseTypes = listOf("code"),
        grantTypes = listOf("authorization_code", "refresh_token"),
        subjectType = "public",
        tokenEndpointAuthMethod = "client_secret_post",
        additionalParameters = parsedAdditionalParameters,
      ),
      parsed,
    )
  }

  @Test
  fun resumePendingAuthorizeReadsEveryKey() {
    val parsed =
      RequestParser.parseResumePendingAuthorize(
        JavaOnlyMap.of(
          "customHeaders", customHeaders,
          "additionalHeaders", additionalHeaders,
          "connectionTimeoutSeconds", 5,
          "dangerouslyAllowInsecureHttpRequests", true,
          "additionalParameters", additionalParameters,
          "clientSecret", "client-secret",
          "clientAuthMethod", "post",
          "skipCodeExchange", true,
        ),
      )

    assertEquals(
      ResumePendingAuthorizeRequest(
        customHeaders = parsedCustomHeaders,
        additionalHeaders = parsedAdditionalHeaders,
        connectionTimeoutMillis = 5000.0,
        dangerouslyAllowInsecureHttpRequests = true,
        additionalParameters = parsedAdditionalParameters,
        clientSecret = "client-secret",
        clientAuthMethod = "post",
        skipCodeExchange = true,
      ),
      parsed,
    )
  }

  @Test
  fun resumePendingAuthorizeWithNothingSetUsesTheDefaults() {
    assertEquals(
      ResumePendingAuthorizeRequest(
        customHeaders = null,
        additionalHeaders = null,
        connectionTimeoutMillis = RequestDefaults.timeoutMillis,
        dangerouslyAllowInsecureHttpRequests = false,
        additionalParameters = null,
        clientSecret = null,
        clientAuthMethod = "basic",
        skipCodeExchange = false,
      ),
      RequestParser.parseResumePendingAuthorize(JavaOnlyMap()),
    )
  }

  @Test
  fun refreshKeepsTheSecretAndDefaultsTheMethodToBasic() {
    val parsed = RequestParser.parseRefresh(JavaOnlyMap.of("clientSecret", "client-secret"))
    assertEquals("client-secret", parsed.clientSecret)
    assertEquals("basic", parsed.clientAuthMethod)
    assertEquals("basic", RequestParser.parseRefresh(JavaOnlyMap()).clientAuthMethod)
  }

  @Test
  fun refreshReadsEveryAndroidKey() {
    val parsed =
      RequestParser.parseRefresh(
        JavaOnlyMap.of(
          "issuer", "https://issuer.example",
          "serviceConfiguration", serviceConfiguration,
          "customHeaders", customHeaders,
          "additionalHeaders", additionalHeaders,
          "connectionTimeoutSeconds", 9,
          "dangerouslyAllowInsecureHttpRequests", true,
          "clientId", "client-id",
          "clientSecret", "client-secret",
          "redirectUrl", "com.example.app:/oauthredirect",
          "refreshToken", "refresh-token",
          "scopes", scopes,
          "additionalParameters", additionalParameters,
          "clientAuthMethod", "post",
          "iosCustomBrowser", "chrome",
          "androidAllowCustomBrowsers", browsers,
        ),
      )

    assertEquals(
      RefreshRequest(
        issuer = "https://issuer.example",
        serviceConfiguration = parsedServiceConfiguration,
        customHeaders = parsedCustomHeaders,
        additionalHeaders = parsedAdditionalHeaders,
        connectionTimeoutMillis = 9000.0,
        dangerouslyAllowInsecureHttpRequests = true,
        clientId = "client-id",
        clientSecret = "client-secret",
        redirectUrl = "com.example.app:/oauthredirect",
        refreshToken = "refresh-token",
        scopes = parsedScopes,
        additionalParameters = parsedAdditionalParameters,
        clientAuthMethod = "post",
        androidAllowCustomBrowsers = parsedBrowsers,
      ),
      parsed,
    )
  }

  @Test
  fun logoutReadsEveryAndroidKey() {
    val parsed =
      RequestParser.parseLogout(
        JavaOnlyMap.of(
          "issuer", "https://issuer.example",
          "serviceConfiguration", serviceConfiguration,
          "idToken", "id-token",
          "postLogoutRedirectUrl", "com.example.app:/logout",
          "additionalParameters", additionalParameters,
          "dangerouslyAllowInsecureHttpRequests", true,
          "iosCustomBrowser", "safari",
          "iosPrefersEphemeralSession", true,
          "androidAllowCustomBrowsers", browsers,
          "androidPrefersEphemeralSession", true,
          "androidUseAuthTab", false,
        ),
      )

    assertEquals(
      LogoutRequest(
        issuer = "https://issuer.example",
        serviceConfiguration = parsedServiceConfiguration,
        idToken = "id-token",
        postLogoutRedirectUrl = "com.example.app:/logout",
        additionalParameters = parsedAdditionalParameters,
        dangerouslyAllowInsecureHttpRequests = true,
        androidAllowCustomBrowsers = parsedBrowsers,
        androidPrefersEphemeralSession = true,
        androidUseAuthTab = false,
      ),
      parsed,
    )
  }

  @Test
  fun revokeReadsEveryKey() {
    val parsed =
      RequestParser.parseRevoke(
        JavaOnlyMap.of(
          "issuer", "https://issuer.example",
          "revocationEndpoint", "https://issuer.example/revoke",
          "clientId", "client-id",
          "clientSecret", "client-secret",
          "tokenToRevoke", "token",
          "sendClientId", true,
          "includeBasicAuth", true,
          "dangerouslyAllowInsecureHttpRequests", true,
          "connectionTimeoutSeconds", 7,
        ),
      )

    assertEquals(
      RevokeRequest(
        issuer = "https://issuer.example",
        revocationEndpoint = "https://issuer.example/revoke",
        clientId = "client-id",
        clientSecret = "client-secret",
        tokenToRevoke = "token",
        sendClientId = true,
        includeBasicAuth = true,
        connectionTimeoutMillis = 7000.0,
        dangerouslyAllowInsecureHttpRequests = true,
      ),
      parsed,
    )
  }

  @Test
  fun revokeWithOnlyTheRequiredKeysTakesTheDefaults() {
    val parsed =
      RequestParser.parseRevoke(
        JavaOnlyMap.of("clientId", "client-id", "tokenToRevoke", "token", "issuer", null, "sendClientId", null),
      )
    assertEquals(
      RevokeRequest(
        issuer = null,
        revocationEndpoint = null,
        clientId = "client-id",
        clientSecret = null,
        tokenToRevoke = "token",
        sendClientId = false,
        includeBasicAuth = false,
        connectionTimeoutMillis = RequestParser.DEFAULT_TIMEOUT_SECONDS * 1000,
        dangerouslyAllowInsecureHttpRequests = false,
      ),
      parsed,
    )
  }

  @Test
  fun revokeRejectsAMissingRequiredKeyOrAWrongType() {
    for (key in listOf("clientId", "tokenToRevoke")) {
      val request = JavaOnlyMap.of("clientId", "client-id", "tokenToRevoke", "token")
      request.putNull(key)
      val error = assertThrows(IllegalArgumentException::class.java) { RequestParser.parseRevoke(request) }
      assertEquals("Request field $key is missing", error.message)
    }
    val wrongTypes =
      listOf(
        "tokenToRevoke" to 1,
        "revocationEndpoint" to true,
        "sendClientId" to "yes",
        "includeBasicAuth" to 1,
        "connectionTimeoutSeconds" to "15",
      )
    for ((key, value) in wrongTypes) {
      val request = JavaOnlyMap.of("clientId", "client-id", "tokenToRevoke", "token", key, value)
      val error = assertThrows(IllegalArgumentException::class.java) { RequestParser.parseRevoke(request) }
      assertTrue(error.message, error.message!!.startsWith("Request field $key must be a "))
    }
  }

  @Test
  fun valuesOfTheWrongTypeAreRejected() {
    val wrongTypes =
      listOf(
        "issuer" to 7,
        "useNonce" to "yes",
        "connectionTimeoutSeconds" to "5",
        "customHeaders" to "X-Header: value",
        "scopes" to "openid profile",
        "clientAuthMethod" to false,
      )
    for ((key, value) in wrongTypes) {
      val error =
        assertThrows(IllegalArgumentException::class.java) {
          RequestParser.parseAuthorize(JavaOnlyMap.of(key, value))
        }
      assertTrue(error.message, error.message!!.startsWith("Request field $key must be a "))
    }
  }

  private fun timeoutsOfEveryRequest(request: ReadableMap): List<Double> =
    listOf(
      RequestParser.parsePrefetchConfiguration(request).connectionTimeoutMillis,
      RequestParser.parseRegister(request).connectionTimeoutMillis,
      RequestParser.parseAuthorize(request).connectionTimeoutMillis,
      RequestParser.parseResumePendingAuthorize(request).connectionTimeoutMillis,
      RequestParser.parseRefresh(request).connectionTimeoutMillis,
    )
}
