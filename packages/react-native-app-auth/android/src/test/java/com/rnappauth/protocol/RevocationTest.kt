package com.rnappauth.protocol

import com.rnappauth.flow.Settlement
import com.rnappauth.requests.RevokeRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.ServerSocket
import java.nio.charset.StandardCharsets
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * The revocation POST on the wire, against a local server. The header and body vectors are the ones
 * 10.0's JS revoke sent (revoke.spec.ts, base64.spec.ts), so the native request stays byte-equal.
 */
class RevocationTest {
  /** One request as the server read it. */
  private class Received(val requestLine: String, val headers: Map<String, String>, val body: String)

  /** A server that answers each connection with [status] (and [extraHeaders]) and records the request. */
  private class Server(private val status: Int, private val extraHeaders: String = "", private val respond: Boolean = true) : AutoCloseable {
    private val socket = ServerSocket(0)
    val received = mutableListOf<Received>()
    val url = "http://127.0.0.1:${socket.localPort}"
    private val accepted = CountDownLatch(1)
    private val worker =
      thread(isDaemon = true) {
        try {
          while (true) {
            val client = socket.accept()
            accepted.countDown()
            client.use {
              received += read(it.getInputStream())
              if (!respond) {
                Thread.sleep(5000)
                return@use
              }
              val reason = if (status in 200..299) "OK" else "Status"
              it.getOutputStream().write(
                "HTTP/1.1 $status $reason\r\n${extraHeaders}Content-Length: 0\r\nConnection: close\r\n\r\n".toByteArray(),
              )
            }
          }
        } catch (_: Exception) {
          // Closed.
        }
      }

    override fun close() {
      socket.close()
      worker.join(1000)
    }

    private fun read(input: InputStream): Received {
      val head = ByteArrayOutputStream()
      while (!head.toString("ISO-8859-1").endsWith("\r\n\r\n")) {
        val byte = input.read()
        if (byte < 0) break
        head.write(byte)
      }
      val lines = head.toString("ISO-8859-1").trimEnd().split("\r\n")
      val headers = lines.drop(1).associate { line -> line.substringBefore(':').lowercase() to line.substringAfter(':').trim() }
      val length = headers["content-length"]?.toInt() ?: 0
      val body = ByteArray(length)
      var read = 0
      while (read < length) {
        val count = input.read(body, read, length - read)
        if (count < 0) break
        read += count
      }
      return Received(lines.first(), headers, String(body, StandardCharsets.UTF_8))
    }
  }

  private fun request(
    clientId: String = "fixture-client",
    clientSecret: String? = null,
    token: String = "fixture-token",
    sendClientId: Boolean = false,
    includeBasicAuth: Boolean = false,
  ) = RevokeRequest(
    issuer = null,
    revocationEndpoint = null,
    clientId = clientId,
    clientSecret = clientSecret,
    tokenToRevoke = token,
    sendClientId = sendClientId,
    includeBasicAuth = includeBasicAuth,
    connectionTimeoutMillis = 5000.0,
    dangerouslyAllowInsecureHttpRequests = true,
  )

  private fun builder(timeoutMillis: Int = 5000, insecure: Boolean = true) =
    HttpConnectionBuilder(ConnectionOptions(emptyMap(), timeoutMillis, allowInsecureHttp = insecure))

  private fun Settlement.failure() = (this as Settlement.Rejected).failure

  @Test
  fun aPostWithTheFormBodyResolvesNull() {
    Server(200).use { server ->
      val settlement = Revocation.post("${server.url}/revoke", request(), builder())
      assertNull((settlement as Settlement.Success).value)
      val received = server.received.single()
      assertEquals("POST /revoke HTTP/1.1", received.requestLine)
      assertEquals("application/x-www-form-urlencoded", received.headers["content-type"])
      assertFalse(received.headers.containsKey("authorization"))
      assertEquals("token=fixture-token", received.body)
    }
  }

  @Test
  fun everyTwoHundredResolves() {
    for (status in listOf(200, 204, 299)) {
      Server(status).use { server ->
        assertTrue(status.toString(), Revocation.post("${server.url}/revoke", request(), builder()) is Settlement.Success)
      }
    }
  }

  @Test
  fun anyOtherStatusRejectsWithRevokeFailedNamingIt() {
    for (status in listOf(301, 302, 303, 307, 308, 400, 401, 503)) {
      Server(status, "Location: http://127.0.0.1:9/elsewhere\r\n").use { server ->
        val failure = Revocation.post("${server.url}/revoke", request(), builder()).failure()
        assertEquals("revoke_failed", failure.code)
        assertEquals("Token revocation failed with HTTP status $status", failure.message)
      }
    }
  }

  @Test
  fun aRedirectIsNotFollowedSoTheTokenStaysWithTheFirstHost() {
    Server(200).use { target ->
      Server(307, "Location: ${target.url}/stolen\r\n").use { server ->
        val failure =
          Revocation.post(
            "${server.url}/revoke",
            request(clientSecret = "fixture-secret", includeBasicAuth = true),
            builder(),
          ).failure()
        assertEquals("Token revocation failed with HTTP status 307", failure.message)
        assertEquals(1, server.received.size)
        assertTrue(target.received.isEmpty())
      }
    }
  }

  @Test
  fun formValuesAreEncodedAsTheJsRevokeEncodedThem() {
    Server(200).use { server ->
      val token = "fixture+token&other=value% !'()~ café"
      val clientId = "fixture+client&other=value% café"
      Revocation.post("${server.url}/revoke", request(clientId = clientId, token = token, sendClientId = true), builder())
      assertEquals(
        "token=fixture%2Btoken%26other%3Dvalue%25+%21%27%28%29%7E+caf%C3%A9&client_id=fixture%2Bclient%26other%3Dvalue%25+caf%C3%A9",
        server.received.single().body,
      )
    }
  }

  @Test
  fun basicAuthenticationIsSentOnlyWhenRequested() {
    Server(200).use { server ->
      Revocation.post("${server.url}/revoke", request(clientSecret = "fixture-secret", includeBasicAuth = true), builder())
      val received = server.received.single()
      assertEquals("Basic Zml4dHVyZS1jbGllbnQ6Zml4dHVyZS1zZWNyZXQ=", received.headers["authorization"])
      assertEquals("token=fixture-token", received.body)
    }
  }

  @Test
  fun theBasicHeaderFormEncodesIdAndSecretBeforeBase64() {
    val vectors =
      listOf(
        Triple("fixture-client", "a+b/c=d%e&f g~é", "Zml4dHVyZS1jbGllbnQ6YSUyQmIlMkZjJTNEZCUyNWUlMjZmK2clN0UlQzMlQTk="),
        Triple("client id*-._", "sécret:€😀", "Y2xpZW50K2lkKi0uXzpzJUMzJUE5Y3JldCUzQSVFMiU4MiVBQyVGMCU5RiU5OCU4MA=="),
      )
    for ((clientId, secret, encoded) in vectors) {
      assertEquals("Basic $encoded", Revocation.basicAuthorization(clientId, secret))
    }
  }

  @Test
  fun base64MatchesTheJsVectors() {
    val vectors =
      listOf(
        "" to "", "f" to "Zg==", "fo" to "Zm8=", "foo" to "Zm9v", "foob" to "Zm9vYg==",
        "fixture-client:fixture-secret" to "Zml4dHVyZS1jbGllbnQ6Zml4dHVyZS1zZWNyZXQ=",
        "café" to "Y2Fmw6k=", "ÿ\u0000" to "w78A", "ł" to "xYI=", "日本" to "5pel5pys", "😀" to "8J+YgA==",
      )
    for ((input, expected) in vectors) {
      assertEquals(input, expected, Revocation.base64(input.toByteArray(StandardCharsets.UTF_8)))
    }
    // Every length mod 3 and every byte value, against the JDK's encoder.
    val random = java.util.Random(0x0c1b64)
    repeat(600) {
      val bytes = ByteArray(random.nextInt(25)).also(random::nextBytes)
      assertEquals(java.util.Base64.getEncoder().encodeToString(bytes), Revocation.base64(bytes))
    }
  }

  @Test
  fun plainHttpWithoutTheFlagIsRefusedBeforeAnyRequest() {
    Server(200).use { server ->
      val failure = Revocation.post("${server.url}/revoke", request(), builder(insecure = false)).failure()
      assertEquals("revoke_failed", failure.code)
      assertEquals("Token revocation request failed", failure.message)
      assertEquals("Only https connections are permitted; set dangerouslyAllowInsecureHttpRequests to allow http", failure.nativeError)
      assertTrue(server.received.isEmpty())
    }
  }

  @Test
  fun aNetworkFailureRejectsWithTheNativeMessage() {
    val port = ServerSocket(0).use { it.localPort }
    val failure = Revocation.post("http://127.0.0.1:$port/revoke", request(), builder()).failure()
    assertEquals("revoke_failed", failure.code)
    assertEquals("Token revocation request failed", failure.message)
    assertNotNull(failure.nativeError)
    assertNull(failure.cause)
  }

  @Test
  fun aRuntimeExceptionFromTheConnectionRejectsInsteadOfEscapingTheThread() {
    // java.net reports a port out of range as IllegalArgumentException, not IOException.
    val failure = Revocation.post("http://127.0.0.1:99999/revoke", request(), builder()).failure()
    assertEquals("revoke_failed", failure.code)
    assertEquals("Token revocation request failed", failure.message)
    assertNotNull(failure.nativeError)
  }

  @Test
  fun theCallsTimeoutBoundsTheRequest() {
    Server(200, respond = false).use { server ->
      val started = System.nanoTime()
      val failure = Revocation.post("${server.url}/revoke", request(), builder(timeoutMillis = 300)).failure()
      val elapsed = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started)
      assertEquals("revoke_failed", failure.code)
      assertNotNull(failure.nativeError)
      assertTrue("took $elapsed ms", elapsed < 3000)
    }
  }
}
