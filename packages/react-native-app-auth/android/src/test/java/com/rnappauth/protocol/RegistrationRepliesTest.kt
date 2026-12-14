package com.rnappauth.protocol

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import net.openid.appauth.AuthorizationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException

/**
 * Every row of test-fixtures/registration-replies.json, on the wire: the registration connection the
 * library gives AppAuth hands AppAuth an accepted reply as it was sent, and fails a rejected one with
 * an IOException, which AppAuth's registration task passes to the call's callback.
 */
class RegistrationRepliesTest {
  private fun replyAsAppAuthReadsIt(reply: String): String =
    ReplyServer(201, reply).use { server ->
      val connection = HttpConnectionBuilder(ConnectionOptions(emptyMap(), 5_000, true), RegistrationReplies).open(server.url)
      connection.requestMethod = "POST"
      connection.setRequestProperty("Content-Type", "application/json")
      connection.doOutput = true
      connection.outputStream.use { it.write("{}".toByteArray()) }
      connection.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
    }

  private val rows: List<JsonObject> =
    JsonParser.parseString(
      File(System.getProperty("rnappauth.registrationReplies") ?: error("rnappauth.registrationReplies is not set")).readText(),
    ).asJsonObject.getAsJsonArray("rows").map { it.asJsonObject }

  @Test
  fun everyRowReachesAppAuthOrFailsTheCall() {
    assertTrue(rows.isNotEmpty())
    for (row in rows) {
      val id = row.get("id").asString
      val reply = row.get("reply").toString()
      if (row.has("rejects")) {
        val thrown = runCatching { replyAsAppAuthReadsIt(reply) }.exceptionOrNull()
        assertTrue("$id: $thrown", thrown is IOException)
        val failure =
          Failures.from(
            AuthorizationException.fromTemplate(AuthorizationException.GeneralErrors.NETWORK_ERROR, thrown),
            Failures.REGISTRATION_FAILED,
          )
        assertEquals(id, Failures.REGISTRATION_FAILED, failure.code)
        assertEquals(id, "The registration response has no valid ${row.get("rejects").asString}", failure.message)
        assertNull(id, failure.nativeError)
      } else {
        val read = JsonParser.parseString(replyAsAppAuthReadsIt(reply)).asJsonObject
        assertEquals(id, row.get("reply"), read)
        assertEquals(id, row.get("clientId").asString, read.get("client_id").asString)
      }
    }
  }

  @Test
  fun errorRepliesStayAsSent() {
    val error = """{"error":"invalid_redirect_uri"}"""
    assertEquals(error, replyAsAppAuthReadsIt(error))
  }
}
