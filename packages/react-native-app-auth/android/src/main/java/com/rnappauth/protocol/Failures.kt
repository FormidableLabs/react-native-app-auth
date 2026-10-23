package com.rnappauth.protocol

import com.rnappauth.flow.Failure
import com.rnappauth.flow.FlowCoordinator
import com.rnappauth.flow.RedirectError
import com.rnappauth.flow.RedirectOutcome
import net.openid.appauth.AuthorizationException

/** Maps AppAuth exceptions to rejections, with the codes and messages 9.x used. */
object Failures {
  const val SERVICE_CONFIGURATION_FETCH_ERROR = "service_configuration_fetch_error"
  const val TOKEN_EXCHANGE_FAILED = "token_exchange_failed"
  const val TOKEN_REFRESH_FAILED = "token_refresh_failed"
  const val REGISTRATION_FAILED = "registration_failed"
  const val RUN_TIME_EXCEPTION = "run_time_exception"

  /**
   * The OAuth error is the code when the provider sent one; otherwise [fallbackCode]. The message is
   * AppAuth's, and the cause's message becomes `error.nativeError` in JS.
   */
  fun from(error: AuthorizationException, fallbackCode: String): Failure =
    Failure(
      code = error.error ?: fallbackCode,
      message = error.localizedMessage ?: error.error,
      cause = error,
      nativeError = error.cause?.localizedMessage,
    )

  fun unexpected(error: Throwable): Failure = Failure(RUN_TIME_EXCEPTION, error.message, error)

  /** Discovery failed: always `service_configuration_fetch_error`, whatever AppAuth reported. */
  fun discovery(error: AuthorizationException?): Failure =
    Failure(
      code = SERVICE_CONFIGURATION_FETCH_ERROR,
      message = error?.localizedMessage ?: "Failed to fetch configuration",
      cause = error,
      nativeError = error?.cause?.localizedMessage,
    )

  /**
   * How an AppAuth exception in a browser result reaches the coordinator:
   * - the person closing the browser is a user cancel;
   * - AppAuth's "no browser" result keeps `browser_not_found`;
   * - AppAuth's state mismatch is a redirect whose state does not match;
   * - an OAuth error from the redirect keeps its code, which wins over the state check;
   * - anything else fails with its OAuth code, or the flow's fallback code when it has none.
   */
  fun browserOutcome(error: AuthorizationException): RedirectOutcome =
    when {
      error == AuthorizationException.GeneralErrors.USER_CANCELED_AUTH_FLOW ->
        RedirectOutcome.UserCancelled(error.localizedMessage)
      error == AuthorizationException.GeneralErrors.PROGRAM_CANCELED_AUTH_FLOW ->
        RedirectOutcome.Failed(redirectError(error, FlowCoordinator.BROWSER_NOT_FOUND))
      error == AuthorizationException.AuthorizationRequestErrors.STATE_MISMATCH ->
        RedirectOutcome.Redirect(error = null, stateMatches = false, iss = null, requestPolicy = null, result = null)
      error.type == AuthorizationException.TYPE_OAUTH_AUTHORIZATION_ERROR ->
        RedirectOutcome.Redirect(redirectError(error, null), stateMatches = true, iss = null, requestPolicy = null, result = null)
      else -> RedirectOutcome.Failed(redirectError(error, null))
    }

  private fun redirectError(error: AuthorizationException, code: String?): RedirectError =
    RedirectError(
      code = code ?: error.error,
      message = error.localizedMessage ?: error.error,
      cause = error,
      nativeError = error.cause?.localizedMessage,
    )
}
