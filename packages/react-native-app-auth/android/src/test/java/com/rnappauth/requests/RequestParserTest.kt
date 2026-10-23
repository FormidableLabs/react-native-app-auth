package com.rnappauth.requests

import com.facebook.react.bridge.JavaOnlyArray
import com.facebook.react.bridge.JavaOnlyMap
import com.facebook.react.bridge.ReadableMap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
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
      "androidUseAuthTab", true,
    )

  @Test
  fun authorizeReadsEveryAndroidKey() {
    val parsed = RequestParser.parseAuthorize(fullAuthorizeRequest())

    assertEquals("https://issuer.example", parsed.issuer)
    assertSame(serviceConfiguration, parsed.serviceConfiguration)
    assertSame(customHeaders, parsed.customHeaders)
    assertSame(additionalHeaders, parsed.additionalHeaders)
    assertEquals(7000.0, parsed.connectionTimeoutMillis, 0.0)
    assertTrue(parsed.dangerouslyAllowInsecureHttpRequests)
    assertEquals("client-id", parsed.clientId)
    assertEquals("client-secret", parsed.clientSecret)
    assertEquals("com.example.app:/oauthredirect", parsed.redirectUrl)
    assertSame(scopes, parsed.scopes)
    assertSame(additionalParameters, parsed.additionalParameters)
    assertFalse(parsed.useNonce)
    assertFalse(parsed.usePKCE)
    assertEquals("post", parsed.clientAuthMethod)
    assertTrue(parsed.skipCodeExchange)
    assertSame(browsers, parsed.androidAllowCustomBrowsers)
    assertTrue(parsed.androidTrustedWebActivity)
    assertTrue(parsed.androidPrefersEphemeralSession)
    assertTrue(parsed.androidUseAuthTab)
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

    assertEquals(15000.0, parsed.connectionTimeoutMillis, 0.0)
    assertFalse(parsed.dangerouslyAllowInsecureHttpRequests)
    assertTrue(parsed.useNonce)
    assertTrue(parsed.usePKCE)
    assertEquals("basic", parsed.clientAuthMethod)
    assertFalse(parsed.skipCodeExchange)
    assertFalse(parsed.androidTrustedWebActivity)
    assertFalse(parsed.androidPrefersEphemeralSession)
    assertFalse(parsed.androidUseAuthTab)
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
  fun absentTimeoutIsTheAndroidDefaultOf15Seconds() {
    assertEquals(15.0, RequestParser.DEFAULT_TIMEOUT_SECONDS, 0.0)
    for (parsed in timeoutsOfEveryRequest(JavaOnlyMap())) {
      assertEquals(15000.0, parsed, 0.0)
    }
  }

  @Test
  fun nullTimeoutIsZeroMillisecondsAs9xSentIt() {
    val request = JavaOnlyMap().apply { putNull("connectionTimeoutSeconds") }
    for (parsed in timeoutsOfEveryRequest(request)) {
      assertEquals(0.0, parsed, 0.0)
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
  fun headerMapsReachTheImplementationUnchanged() {
    val request = JavaOnlyMap.of("customHeaders", customHeaders, "additionalHeaders", additionalHeaders)

    for (parsed in listOf(
      RequestParser.parseAuthorize(request).customHeaders,
      RequestParser.parseRefresh(request).customHeaders,
      RequestParser.parseRegister(request).customHeaders,
      RequestParser.parsePrefetchConfiguration(request).customHeaders,
      RequestParser.parseResumePendingAuthorize(request).customHeaders,
    )) {
      assertSame(customHeaders, parsed)
      val headers = parsed as ReadableMap
      assertEquals("a", headers.getMap("authorize")?.getString("X-Authorize"))
      assertEquals("t", headers.getMap("token")?.getString("X-Token"))
      assertEquals("r", headers.getMap("register")?.getString("X-Register"))
    }
    assertSame(additionalHeaders, RequestParser.parseAuthorize(request).additionalHeaders)
    assertSame(additionalHeaders, RequestParser.parseRefresh(request).additionalHeaders)
  }

  @Test
  fun browserListsReachTheImplementationUnchanged() {
    // Unknown names pass through too: the 9.x implementation skips them.
    val listed = JavaOnlyArray.of("chrome", "chromeCustomTab", "firefox", "unknown-browser")
    val request = JavaOnlyMap.of("androidAllowCustomBrowsers", listed)
    assertSame(listed, RequestParser.parseAuthorize(request).androidAllowCustomBrowsers)
    assertSame(listed, RequestParser.parseRefresh(request).androidAllowCustomBrowsers)
    assertSame(listed, RequestParser.parseLogout(request).androidAllowCustomBrowsers)

    val empty = JavaOnlyArray()
    assertSame(empty, RequestParser.parseAuthorize(JavaOnlyMap.of("androidAllowCustomBrowsers", empty)).androidAllowCustomBrowsers)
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
        ),
      )

    assertEquals(
      PrefetchConfigurationRequest(
        issuer = "https://issuer.example",
        serviceConfiguration = serviceConfiguration,
        customHeaders = customHeaders,
        additionalHeaders = additionalHeaders,
        connectionTimeoutMillis = 30000.0,
        dangerouslyAllowInsecureHttpRequests = true,
        warmAndPrefetchChrome = true,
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
        serviceConfiguration = serviceConfiguration,
        customHeaders = customHeaders,
        additionalHeaders = additionalHeaders,
        connectionTimeoutMillis = 5000.0,
        dangerouslyAllowInsecureHttpRequests = true,
        redirectUrls = redirectUrls,
        responseTypes = responseTypes,
        grantTypes = grantTypes,
        subjectType = "public",
        tokenEndpointAuthMethod = "client_secret_post",
        additionalParameters = additionalParameters,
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
        customHeaders = customHeaders,
        additionalHeaders = additionalHeaders,
        connectionTimeoutMillis = 5000.0,
        dangerouslyAllowInsecureHttpRequests = true,
        additionalParameters = additionalParameters,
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
        connectionTimeoutMillis = 15000.0,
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
        serviceConfiguration = serviceConfiguration,
        customHeaders = customHeaders,
        additionalHeaders = additionalHeaders,
        connectionTimeoutMillis = 9000.0,
        dangerouslyAllowInsecureHttpRequests = true,
        clientId = "client-id",
        clientSecret = "client-secret",
        redirectUrl = "com.example.app:/oauthredirect",
        refreshToken = "refresh-token",
        scopes = scopes,
        additionalParameters = additionalParameters,
        clientAuthMethod = "post",
        androidAllowCustomBrowsers = browsers,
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
          "androidUseAuthTab", true,
        ),
      )

    assertEquals(
      LogoutRequest(
        issuer = "https://issuer.example",
        serviceConfiguration = serviceConfiguration,
        idToken = "id-token",
        postLogoutRedirectUrl = "com.example.app:/logout",
        additionalParameters = additionalParameters,
        dangerouslyAllowInsecureHttpRequests = true,
        androidAllowCustomBrowsers = browsers,
        androidPrefersEphemeralSession = true,
        androidUseAuthTab = true,
      ),
      parsed,
    )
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
