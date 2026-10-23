package com.rnappauth.browser

import android.content.Intent
import com.rnappauth.flow.Delivery
import com.rnappauth.flow.FlowKind
import com.rnappauth.flow.RedirectError
import com.rnappauth.flow.RedirectOutcome
import com.rnappauth.protocol.AppAuthRequests
import com.rnappauth.protocol.Failures
import com.rnappauth.results.ResultMaps
import com.rnappauth.results.fields
import net.openid.appauth.AuthorizationException
import net.openid.appauth.AuthorizationResponse
import net.openid.appauth.EndSessionResponse

/**
 * Turns the activity results AppAuth sends back (request codes 52 and 53) into deliveries for the
 * flow coordinator. AppAuth has already compared `state`; a redirect error, a cancel and a missing
 * browser arrive as AppAuth exceptions in the Intent. The Intent itself is the delivery's identity.
 */
object BrowserResults {
  private const val ISS = "iss"

  fun authorization(data: Intent?): Delivery {
    if (data == null) return closedWithoutResult(FlowKind.Authorize)
    val outcome =
      parse(data) {
        val response =
          AuthorizationResponse.fromIntent(data)
            ?: return@parse RedirectOutcome.Failed(RedirectError(null, "No authorization response in activity result"))
        RedirectOutcome.Redirect(
          error = null,
          stateMatches = response.state == response.request.state,
          iss = response.additionalParameters[ISS],
          requestPolicy = AppAuthRequests.issuerPolicy(response.request.configuration),
          result = ResultMaps.authorizeCode(response.fields()),
          response = response,
        )
      }
    return Delivery(data, FlowKind.Authorize, outcome)
  }

  fun endSession(data: Intent?): Delivery {
    if (data == null) return closedWithoutResult(FlowKind.Logout)
    val outcome =
      parse(data) {
        val response =
          EndSessionResponse.fromIntent(data)
            ?: return@parse RedirectOutcome.Failed(RedirectError(null, "No end session response in activity result"))
        RedirectOutcome.Redirect(
          error = null,
          stateMatches = response.state == response.request.state,
          iss = null,
          requestPolicy = null,
          result = ResultMaps.endSession(response.fields()),
          response = response,
        )
      }
    return Delivery(data, FlowKind.Logout, outcome)
  }

  private inline fun parse(data: Intent, response: () -> RedirectOutcome): RedirectOutcome =
    try {
      AuthorizationException.fromIntent(data)?.let(Failures::browserOutcome) ?: response()
    } catch (error: Exception) {
      RedirectOutcome.Failed(RedirectError(Failures.RUN_TIME_EXCEPTION, error.message, error))
    }

  // An activity result without data: the browser activity went away without answering. 9.x treated
  // it as a cancel; it is never kept for recovery, as 9.x cleared the stash for it.
  private fun closedWithoutResult(kind: FlowKind): Delivery =
    Delivery(Any(), kind, RedirectOutcome.UserCancelled("The browser closed without a result"), recoverable = false)
}
