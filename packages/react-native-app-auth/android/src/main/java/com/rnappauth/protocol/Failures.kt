package com.rnappauth.protocol

import com.rnappauth.flow.Failure
import com.rnappauth.flow.RedirectError
import net.openid.appauth.AuthorizationException

/** Maps AppAuth exceptions to rejections, with the codes and messages 9.x used. */
internal object Failures {
  const val SERVICE_CONFIGURATION_FETCH_ERROR = "service_configuration_fetch_error"
  const val TOKEN_EXCHANGE_FAILED = "token_exchange_failed"
  const val TOKEN_REFRESH_FAILED = "token_refresh_failed"
  const val REGISTRATION_FAILED = "registration_failed"
  const val RUN_TIME_EXCEPTION = "run_time_exception"

  /**
   * The OAuth error is the code when the provider sent one; otherwise [fallbackCode]. The message is
   * AppAuth's, and the cause's message becomes `error.nativeError` in JS. A [MalformedReply]
   * gives [fallbackCode] and its own message.
   */
  fun from(error: AuthorizationException, fallbackCode: String): Failure {
    val malformed = error.cause as? MalformedReply
    if (malformed != null) return Failure(fallbackCode, malformed.message, error)
    return Failure(
      code = error.error ?: fallbackCode,
      message = error.localizedMessage ?: error.error,
      cause = error,
      nativeError = error.cause?.localizedMessage,
    )
  }

  fun unexpected(error: Throwable): Failure = Failure(RUN_TIME_EXCEPTION, error.message, error)

  /** Discovery failed: always `service_configuration_fetch_error`, whatever AppAuth reported. */
  fun discovery(error: AuthorizationException?): Failure =
    Failure(
      code = SERVICE_CONFIGURATION_FETCH_ERROR,
      message = error?.localizedMessage ?: "Failed to fetch configuration",
      cause = error,
      nativeError = error?.cause?.localizedMessage,
    )

  /** An OAuth error from a redirect: its code and AppAuth's message, used once the state and issuer checks pass. */
  fun redirectError(error: AuthorizationException): RedirectError =
    RedirectError(
      code = error.error,
      message = error.localizedMessage ?: error.error,
      cause = error,
      nativeError = error.cause?.localizedMessage,
    )
}
