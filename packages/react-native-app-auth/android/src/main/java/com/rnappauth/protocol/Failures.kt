package com.rnappauth.protocol

import com.rnappauth.flow.Failure
import com.rnappauth.flow.RedirectError
import net.openid.appauth.AuthorizationException
import org.json.JSONException

/** Maps AppAuth exceptions to rejections, with the codes and messages 9.x used. */
internal object Failures {
  const val SERVICE_CONFIGURATION_FETCH_ERROR = "service_configuration_fetch_error"
  const val TOKEN_EXCHANGE_FAILED = "token_exchange_failed"
  const val TOKEN_REFRESH_FAILED = "token_refresh_failed"
  const val REGISTRATION_FAILED = "registration_failed"
  const val RUN_TIME_EXCEPTION = "run_time_exception"
  /**
   * `nativeError` for a reply AppAuth could not parse. AppAuth reports it with the JSONException as
   * the cause, and Android's org.json quotes the text it read in that message: an HTML error page,
   * or a body with tokens or session data. AppAuth does not pass the HTTP status on.
   */
  const val UNPARSABLE_REPLY = "The response is not valid JSON"

  /**
   * The OAuth error is the code when the provider sent one; otherwise [fallbackCode]. The message is
   * AppAuth's, and the cause's message becomes `error.nativeError` in JS ([UNPARSABLE_REPLY] for a
   * reply AppAuth could not parse). A [RejectedReply] gives [fallbackCode] and its own message.
   */
  fun from(error: AuthorizationException, fallbackCode: String): Failure {
    val rejected = error.cause as? RejectedReply
    if (rejected != null) return Failure(fallbackCode, rejected.message, error, rejected.nativeError)
    return Failure(
      code = error.error ?: fallbackCode,
      message = error.localizedMessage ?: error.error,
      cause = error,
      nativeError = nativeError(error.cause),
    )
  }

  private fun nativeError(cause: Throwable?): String? =
    if (cause is JSONException) UNPARSABLE_REPLY else cause?.localizedMessage

  fun unexpected(error: Throwable): Failure = Failure(RUN_TIME_EXCEPTION, error.message, error)

  /** Discovery failed: always `service_configuration_fetch_error`, whatever AppAuth reported. */
  fun discovery(error: AuthorizationException?): Failure =
    Failure(
      code = SERVICE_CONFIGURATION_FETCH_ERROR,
      message = error?.localizedMessage ?: "Failed to fetch configuration",
      cause = error,
      nativeError = nativeError(error?.cause),
    )

  /** An OAuth error from a redirect: its code and AppAuth's message, used once the state and issuer checks pass. */
  fun redirectError(error: AuthorizationException): RedirectError =
    RedirectError(
      code = error.error,
      message = error.localizedMessage ?: error.error,
      cause = error,
      nativeError = nativeError(error.cause),
    )
}
