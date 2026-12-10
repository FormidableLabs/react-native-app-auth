package com.rnappauth.protocol

import com.rnappauth.flow.RedirectOutcome
import com.rnappauth.requests.CustomHeaders
import com.rnappauth.requests.RefreshRequest
import net.openid.appauth.AuthorizationException
import net.openid.appauth.ClientSecretBasic
import net.openid.appauth.ClientSecretPost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.net.ServerSocket
import java.nio.charset.StandardCharsets
import javax.net.ssl.HttpsURLConnection
import kotlin.concurrent.thread

class ConnectionsTest {
  @Test
  fun httpsIsAlwaysAllowed() {
    val connection = HttpConnectionBuilder(ConnectionOptions(emptyMap(), 1000, allowInsecureHttp = false)).open("https://issuer.example/token")
    assertTrue(connection is HttpsURLConnection)
  }

  @Test
  fun httpNeedsTheInsecureFlag() {
    val strict = HttpConnectionBuilder(ConnectionOptions(emptyMap(), 1000, allowInsecureHttp = false))
    val error = assertThrows(IOException::class.java) { strict.open("http://127.0.0.1:9/token") }
    assertTrue(error.message!!.contains("dangerouslyAllowInsecureHttpRequests"))
    HttpConnectionBuilder(ConnectionOptions(emptyMap(), 1000, allowInsecureHttp = true)).open("http://127.0.0.1:9/token")
  }

  @Test
  fun otherSchemesAreRejectedEvenWhenInsecure() {
    val insecure = HttpConnectionBuilder(ConnectionOptions(emptyMap(), 1000, allowInsecureHttp = true))
    assertThrows(IOException::class.java) { insecure.open("ftp://issuer.example/token") }
    assertThrows(IOException::class.java) { insecure.open("file:///etc/hosts") }
  }

  @Test
  fun aPlainHttpDiscoveryWithoutTheFlagRejectsInsteadOfCrashing() {
    // AppAuth's discovery, token and registration tasks catch only IOException and JSONException
    // around openConnection; any other exception escapes the background task and crashes the app.
    // This is what the discovery task does with the builder's exception, then how the core reports it.
    val builder = HttpConnectionBuilder(ConnectionOptions(emptyMap(), 1000, allowInsecureHttp = false))
    val failure =
      try {
        builder.open("http://127.0.0.1:9/.well-known/openid-configuration")
        null
      } catch (error: IOException) {
        Failures.discovery(AuthorizationException.fromTemplate(AuthorizationException.GeneralErrors.NETWORK_ERROR, error))
      }
    assertEquals("service_configuration_fetch_error", failure!!.code)
    assertEquals("Only https connections are permitted; set dangerouslyAllowInsecureHttpRequests to allow http", failure.nativeError)
  }

  @Test
  fun aHeaderTheConnectionRefusesFailsTheCallInsteadOfCrashing() {
    // setRequestProperty throws IllegalArgumentException for a CR or LF (Android's OkHttp-based
    // connection also for other control and non-ASCII characters); JS validation stops most of
    // these, and the builder turns the rest into the IOException AppAuth's tasks catch.
    for (headers in listOf(mapOf("X-Test" to "a\r\nInjected: 1"), mapOf("X-Test\nInjected" to "a"))) {
      val builder = HttpConnectionBuilder(ConnectionOptions(headers, 1000, allowInsecureHttp = false))
      val error = assertThrows(IOException::class.java) { builder.open("https://issuer.example/token") }
      assertTrue(error.cause is IllegalArgumentException)
      assertFalse(error.message, error.message!!.contains("Injected: 1"))
    }
  }

  @Test
  fun insecureModeKeepsTlsVerification() {
    // The 9.x trust-all socket factory and hostname verifier are gone.
    val connection =
      HttpConnectionBuilder(ConnectionOptions(emptyMap(), 1000, allowInsecureHttp = true)).open("https://issuer.example/token") as HttpsURLConnection
    assertSame(HttpsURLConnection.getDefaultSSLSocketFactory(), connection.sslSocketFactory)
    assertSame(HttpsURLConnection.getDefaultHostnameVerifier(), connection.hostnameVerifier)
  }

  @Test
  fun timeoutsApplyToConnectAndRead() {
    val connection = HttpConnectionBuilder(ConnectionOptions(emptyMap(), 2500, allowInsecureHttp = false)).open("https://issuer.example/token")
    assertEquals(2500, connection.connectTimeout)
    assertEquals(2500, connection.readTimeout)
    assertFalse(connection.instanceFollowRedirects)
  }

  @Test
  fun headersAreSentOnTheWire() {
    ServerSocket(0).use { server ->
      var received = ""
      val reader =
        thread {
          server.accept().use { socket ->
            val lines = BufferedReader(InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8))
            received = generateSequence { lines.readLine() }.takeWhile { it.isNotEmpty() }.joinToString("\n")
            socket.getOutputStream().write("HTTP/1.1 204 No Content\r\nConnection: close\r\n\r\n".toByteArray())
          }
        }
      val options = ConnectionOptions(mapOf("X-Tenant" to "a", "Authorization" to "Bearer t"), 5000, allowInsecureHttp = true)
      val connection = HttpConnectionBuilder(options).open("http://127.0.0.1:${server.localPort}/token")
      assertEquals(204, connection.responseCode)
      reader.join(5000)
      assertTrue(received, received.contains("X-Tenant: a"))
      assertTrue(received, received.contains("Authorization: Bearer t"))
    }
  }

  @Test
  fun connectionOptionsPickTheEndpointsHeaders() {
    val custom = CustomHeaders(mapOf("X-A" to "authorize", "X-Same" to "custom"), mapOf("X-T" to "token"), mapOf("X-R" to "register"))
    val additional = mapOf("X-Every" to "e", "X-Same" to "additional")
    assertEquals(
      mapOf("X-Every" to "e", "X-Same" to "custom", "X-A" to "authorize"),
      ConnectionOptions.of(Endpoint.Authorize, custom, additional, 1000.0, false).headers,
    )
    assertEquals(mapOf("X-Every" to "e", "X-Same" to "additional", "X-T" to "token"), ConnectionOptions.of(Endpoint.Token, custom, additional, 1000.0, false).headers)
    assertEquals(mapOf("X-R" to "register"), ConnectionOptions.of(Endpoint.Register, custom, null, 1000.0, false).headers)
    assertEquals(emptyMap<String, String>(), ConnectionOptions.of(null, custom, null, 1000.0, false).headers)
    assertEquals(1500, ConnectionOptions.of(null, null, null, 1500.9, true).timeoutMillis)
  }

  @Test
  fun aTimeoutBelowOneMillisecondStaysATimeout() {
    // HttpURLConnection reads 0 as no timeout at all.
    assertEquals(1, ConnectionOptions.of(null, null, null, 0.4, false).timeoutMillis)
    assertEquals(1, ConnectionOptions.of(null, null, null, 0.999, false).timeoutMillis)
  }
}

class ParametersTest {
  @Test
  fun builtInAuthorizationParametersGoThroughTheBuilder() {
    val split =
      Parameters.splitAuthorization(
        mapOf(
          "display" to "page", "login_hint" to "a@b", "prompt" to "login", "state" to "s", "nonce" to "n",
          "ui_locales" to "en", "response_mode" to "query", "audience" to "api",
        ),
      )
    assertEquals(setOf("display", "login_hint", "prompt", "state", "nonce", "ui_locales", "response_mode"), split.builtIn.keys)
    assertEquals(mapOf("audience" to "api"), split.additional)
  }

  /**
   * AppAuth throws for an additional parameter it takes through its builder. Every one of them that
   * the config does not already set must go through the builder, or an app that passes it fails.
   */
  @Test
  fun everyParameterAppAuthTakesThroughItsBuilderIsRouted() {
    val field = net.openid.appauth.AuthorizationRequest::class.java.getDeclaredField("BUILT_IN_PARAMS")
    field.isAccessible = true
    @Suppress("UNCHECKED_CAST")
    val appAuth = field.get(null) as Set<String>
    val fromConfig = setOf("client_id", "redirect_uri", "response_type", "scope", "code_challenge", "code_challenge_method")
    // `nonce` also goes through the builder, so that `useNonce: false` can clear it.
    assertEquals(appAuth - fromConfig, Parameters.AUTHORIZATION_BUILT_IN.toSet() - "nonce")
    val split = Parameters.splitAuthorization(mapOf("claims" to "{}", "claims_locales" to "en", "audience" to "api"))
    assertEquals(setOf("claims", "claims_locales"), split.builtIn.keys)
    assertEquals(mapOf("audience" to "api"), Parameters.forCodeExchange(mapOf("claims" to "{}", "claims_locales" to "en", "audience" to "api")))
  }

  @Test
  fun theCodeExchangeDropsBrowserOnlyParameters() {
    assertEquals(
      mapOf("audience" to "api"),
      Parameters.forCodeExchange(mapOf("audience" to "api", "prompt" to "login", "nonce" to "n", "state" to "s")),
    )
    assertEquals(emptyMap<String, String>(), Parameters.forCodeExchange(null))
  }

  /**
   * The refresh body AppAuth posts beyond its own fields: the parameters the refresh request is built
   * with plus the client authentication's, as performTokenRequest adds them.
   */
  private fun refreshBody(clientSecret: String?, clientAuthMethod: String): Map<String, String> {
    val request =
      RefreshRequest(
        issuer = null,
        serviceConfiguration = null,
        customHeaders = null,
        additionalHeaders = null,
        connectionTimeoutMillis = 1000.0,
        dangerouslyAllowInsecureHttpRequests = false,
        clientId = "client-id",
        clientSecret = clientSecret,
        redirectUrl = "com.example:/callback",
        refreshToken = "r",
        scopes = null,
        additionalParameters = mapOf("a" to "1"),
        clientAuthMethod = clientAuthMethod,
        androidAllowCustomBrowsers = null,
      )
    return AppAuthRequests.refreshParameters(request) +
      AppAuthRequests.clientAuthentication(request.clientSecret, request.clientAuthMethod)?.getRequestParameters("client-id").orEmpty()
  }

  @Test
  fun aBasicRefreshSendsTheSecretOnlyInTheHeader() {
    assertEquals(mapOf("a" to "1"), refreshBody("s", "basic"))
    assertTrue(AppAuthRequests.clientAuthentication("s", "basic") is ClientSecretBasic)
  }

  @Test
  fun aPostRefreshSendsTheSecretOnceInTheBody() {
    assertEquals(mapOf("a" to "1", "client_id" to "client-id", "client_secret" to "s"), refreshBody("s", "post"))
  }

  @Test
  fun aRefreshWithoutASecretSendsNone() {
    assertEquals(mapOf("a" to "1"), refreshBody(null, "basic"))
    assertEquals(mapOf("a" to "1"), refreshBody(null, "post"))
  }

  @Test
  fun endSessionTakesStateThroughTheBuilder() {
    val split = Parameters.splitEndSession(mapOf("state" to "s", "ui_locales" to "en"))
    assertEquals("s", split.state)
    assertEquals(mapOf("ui_locales" to "en"), split.additional)
    assertNull(Parameters.splitEndSession(null).state)
  }

  @Test
  fun scopesJoinWithSpaces() {
    assertEquals("openid profile", Parameters.scopeString(listOf("openid", "profile")))
    assertEquals("", Parameters.scopeString(emptyList()))
    assertNull(Parameters.scopeString(null))
  }

  @Test
  fun clientAuthenticationNeedsASecretAndDefaultsToBasic() {
    // 9.x threw a NullPointerException when clientAuthMethod was null.
    assertNull(AppAuthRequests.clientAuthentication(null, "post"))
    assertTrue(AppAuthRequests.clientAuthentication("secret", "post") is ClientSecretPost)
    assertTrue(AppAuthRequests.clientAuthentication("secret", "basic") is ClientSecretBasic)
    assertTrue(AppAuthRequests.clientAuthentication("secret", null) is ClientSecretBasic)
  }
}

class FailuresTest {
  @Test
  fun anOAuthErrorIsTheCode() {
    val failure = Failures.from(AuthorizationException.TokenRequestErrors.INVALID_GRANT, Failures.TOKEN_EXCHANGE_FAILED)
    assertEquals("invalid_grant", failure.code)
  }

  @Test
  fun otherErrorsTakeTheFallbackAndKeepTheNativeCause() {
    val cause = java.io.IOException("Connection refused")
    val error = AuthorizationException.fromTemplate(AuthorizationException.GeneralErrors.NETWORK_ERROR, cause)
    val failure = Failures.from(error, Failures.TOKEN_REFRESH_FAILED)
    assertEquals("token_refresh_failed", failure.code)
    assertEquals("Network error", failure.message)
    assertEquals("Connection refused", failure.nativeError)
    assertSame(error, failure.cause)
  }

  @Test
  fun anErrorRedirectKeepsItsOAuthCode() {
    val error = Failures.redirectError(AuthorizationException.AuthorizationRequestErrors.ACCESS_DENIED)
    assertEquals("access_denied", error.code)
    assertSame(AuthorizationException.AuthorizationRequestErrors.ACCESS_DENIED, error.cause)
  }
}
