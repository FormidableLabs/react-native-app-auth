package com.rnappauth.protocol

import net.openid.appauth.AuthorizationException
import net.openid.appauth.AuthorizationException.GeneralErrors
import org.json.JSONException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.net.SocketTimeoutException

/**
 * What reaches JS when AppAuth cannot parse a reply. AppAuth-Android 0.11.1 parses discovery, token
 * and registration replies (a non-2xx one from the error stream) with `new JSONObject(body)`, and
 * reports a failure as JSON_DESERIALIZATION_ERROR with the JSONException as its cause. Android's
 * org.json quotes the text it read in that message ("Value <html>… of type java.lang.String cannot
 * be converted to JSONObject"); the JVM's does not, so the exception is built here as Android builds it.
 */
class UnparsableReplyTest {
  private val marker = "BODY-ONLY-MARKER"
  private val unparsable =
    AuthorizationException.fromTemplate(
      GeneralErrors.JSON_DESERIALIZATION_ERROR,
      JSONException("Value <html>$marker session=abc</html> of type java.lang.String cannot be converted to JSONObject"),
    )

  @Test
  fun aReplyAppAuthCouldNotParseNeverReachesTheRejection() {
    val failures =
      listOf(
        Failures.from(unparsable, Failures.TOKEN_EXCHANGE_FAILED),
        Failures.from(unparsable, Failures.TOKEN_REFRESH_FAILED),
        Failures.from(unparsable, Failures.REGISTRATION_FAILED),
        Failures.discovery(unparsable),
      )
    for (failure in failures) {
      assertFalse("${failure.code}: ${failure.message}", failure.message.orEmpty().contains(marker))
      assertEquals(failure.code, Failures.UNPARSABLE_REPLY, failure.nativeError)
    }
    assertEquals(
      listOf(Failures.TOKEN_EXCHANGE_FAILED, Failures.TOKEN_REFRESH_FAILED, Failures.REGISTRATION_FAILED, "service_configuration_fetch_error"),
      failures.map { it.code },
    )
    assertEquals(unparsable.localizedMessage, failures.first().message)
  }

  @Test
  fun aNetworkCauseKeepsItsMessage() {
    val timeout = AuthorizationException.fromTemplate(GeneralErrors.NETWORK_ERROR, SocketTimeoutException("timeout"))
    assertEquals("timeout", Failures.from(timeout, Failures.TOKEN_REFRESH_FAILED).nativeError)
    assertEquals("timeout", Failures.discovery(timeout).nativeError)
  }
}
