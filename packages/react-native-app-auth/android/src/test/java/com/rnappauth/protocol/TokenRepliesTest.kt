package com.rnappauth.protocol

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import net.openid.appauth.AuthorizationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException

/**
 * Every row of test-fixtures/token-replies.json, on the wire: the token connection the library gives
 * AppAuth, used as AppAuth's token request uses it, hands AppAuth a reply body with the row's token
 * type and an `expires_in` AppAuth reads as the row's seconds, or none.
 */
class TokenRepliesTest {
  /** The body AppAuth reads, with the calls its token request makes on the connection. */
  private fun replyAsAppAuthReadsIt(status: Int, reply: String, tokenReplies: Boolean = true): String =
    ReplyServer(status, reply).use { server ->
      val connection = HttpConnectionBuilder(ConnectionOptions(emptyMap(), 5_000, true), if (tokenReplies) TokenReplies else null).open(server.url)
      connection.requestMethod = "POST"
      connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
      if (connection.getRequestProperty("Accept").isNullOrEmpty()) connection.setRequestProperty("Accept", "application/json")
      connection.doOutput = true
      connection.outputStream.use { it.write("grant_type=refresh_token".toByteArray()) }
      val stream = if (connection.responseCode in 200..299) connection.inputStream else connection.errorStream
      stream.use { it.readBytes().toString(Charsets.UTF_8) }
    }

  /** `expires_in` as AppAuth's `JsonUtil.getLongIfDefined` reads it (Android's `JSONObject.getLong`). */
  private fun seconds(value: JsonElement): Long? {
    val primitive = value.takeIf { it.isJsonPrimitive }?.asJsonPrimitive ?: return null
    return when {
      primitive.isNumber -> primitive.asNumber.toLong()
      primitive.isString -> primitive.asString.toDoubleOrNull()?.toLong()
      else -> null
    }
  }

  private val rows: List<JsonObject> =
    JsonParser.parseString(File(System.getProperty("rnappauth.tokenReplies") ?: error("rnappauth.tokenReplies is not set")).readText())
      .asJsonObject.getAsJsonArray("rows").map { it.asJsonObject }

  @Test
  fun everyRowReachesAppAuthAsOnIos() {
    assertTrue(rows.isNotEmpty())
    for (row in rows) {
      val id = row.get("id").asString
      if (row.has("rejects")) {
        val field = row.get("rejects").asString
        val thrown = runCatching { replyAsAppAuthReadsIt(200, row.get("reply").toString()) }.exceptionOrNull()
        assertTrue("$id: $thrown", thrown is IOException)
        // AppAuth's token request turns an IOException from the connection into this callback error.
        val error = AuthorizationException.fromTemplate(AuthorizationException.GeneralErrors.NETWORK_ERROR, thrown)
        for (code in listOf(Failures.TOKEN_EXCHANGE_FAILED, Failures.TOKEN_REFRESH_FAILED)) {
          val failure = Failures.from(error, code)
          assertEquals(id, code, failure.code)
          assertEquals(id, "The token response has no valid $field", failure.message)
          assertNull(id, failure.nativeError)
        }
        continue
      }
      val read = JsonParser.parseString(replyAsAppAuthReadsIt(200, row.get("reply").toString())).asJsonObject
      val tokenType = read.get("token_type")
      assertTrue(id, tokenType != null && tokenType.isJsonPrimitive && tokenType.asJsonPrimitive.isString)
      assertEquals(id, row.get("tokenType").asString, tokenType.asString)
      val expected = row.get("expiresInSeconds").takeUnless { it.isJsonNull }?.asLong
      if (expected == null) {
        assertFalse(id, read.has("expires_in"))
      } else {
        assertEquals(id, expected, seconds(read.get("expires_in")))
      }
      assertEquals(id, "a", read.get("access_token").asString)
      if (row.has("refreshToken")) {
        val refresh = row.get("refreshToken").takeUnless { it.isJsonNull }?.asString
        assertEquals(id, refresh, read.get("refresh_token")?.takeUnless { it.isJsonNull }?.asString)
        if (refresh == null) assertFalse(id, read.has("refresh_token"))
      }
    }
  }

  @Test
  fun otherErrorStatusRepliesRejectWithTheirStatus() {
    // AppAuth reads the body of any error status, and one without `error` as a token response.
    val emptyToken = """{"token_type":"Bearer","access_token":""}"""
    val replies =
      listOf(
        400 to emptyToken,
        500 to emptyToken,
        500 to """{"access_token":"a","token_type":"Bearer"}""",
        400 to """{"error":42}""",
        400 to """{"error":null}""",
        400 to """{"error":""}""",
        500 to """{"error":"invalid_grant"}""",
        502 to "<html>Bad gateway</html>",
        503 to "",
      )
    for ((status, reply) in replies) {
      val thrown = runCatching { replyAsAppAuthReadsIt(status, reply) }.exceptionOrNull()
      assertTrue("$status $reply: $thrown", thrown is IOException)
      val error = AuthorizationException.fromTemplate(AuthorizationException.GeneralErrors.NETWORK_ERROR, thrown)
      for (code in listOf(Failures.TOKEN_EXCHANGE_FAILED, Failures.TOKEN_REFRESH_FAILED)) {
        val failure = Failures.from(error, code)
        assertEquals("$status $reply", code, failure.code)
        assertEquals("$status $reply", "HTTP status $status", failure.message)
        assertEquals("$status $reply", "HTTP status $status", failure.nativeError)
      }
    }
  }

  @Test
  fun errorRepliesAndOtherCallsStayAsSent() {
    val error = """{"error":"invalid_grant"}"""
    assertEquals(error, replyAsAppAuthReadsIt(200, error))
    assertEquals(error, replyAsAppAuthReadsIt(400, error))
    val clientError = """{"error":"invalid_client","error_description":"Unknown client"}"""
    assertEquals(clientError, replyAsAppAuthReadsIt(401, clientError))
    assertEquals("not json", replyAsAppAuthReadsIt(200, "not json"))
    val registration = """{"client_id":"c"}"""
    assertEquals(registration, replyAsAppAuthReadsIt(200, registration, tokenReplies = false))
  }
}
