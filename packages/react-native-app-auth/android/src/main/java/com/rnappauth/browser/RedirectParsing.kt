package com.rnappauth.browser

import android.net.Uri
import com.rnappauth.flow.RedirectError
import com.rnappauth.flow.RedirectOutcome
import com.rnappauth.protocol.AppAuthRequests
import com.rnappauth.protocol.Failures
import com.rnappauth.results.ResultMaps
import com.rnappauth.results.fields
import net.openid.appauth.AuthorizationException
import net.openid.appauth.AuthorizationRequest
import net.openid.appauth.AuthorizationResponse
import net.openid.appauth.EndSessionRequest
import net.openid.appauth.EndSessionResponse

/**
 * Parses a redirect against the request that was sent, as AppAuth's AuthorizationManagementActivity
 * did: an `error` parameter becomes the OAuth error, anything else becomes AppAuth's response.
 * Unlike AppAuth, a `state` that does not match is not turned into an error here: the redirect
 * carries its `state` and whether it matched this request, and the coordinator decides (I4).
 */
internal object RedirectParsing {
  private const val STATE = "state"
  private const val ISS = "iss"

  fun authorization(request: AuthorizationRequest, uri: Uri): RedirectOutcome =
    parse {
      val policy = AppAuthRequests.issuerPolicy(request.configuration)
      if (uri.getQueryParameter(AuthorizationException.PARAM_ERROR) != null) {
        val state = uri.getQueryParameter(STATE)
        val error = Failures.redirectError(AuthorizationException.fromOAuthRedirect(uri))
        RedirectOutcome.Redirect(error, state, state == request.state, uri.getQueryParameter(ISS), policy, result = null)
      } else {
        val response = AuthorizationResponse.Builder(request).fromUri(uri).build()
        RedirectOutcome.Redirect(
          error = null,
          state = response.state,
          stateMatches = response.state == request.state,
          iss = response.additionalParameters[ISS],
          requestPolicy = policy,
          result = ResultMaps.authorizeCode(response.fields()),
          response = response,
        )
      }
    }

  // EndSessionResponse.Builder.fromUri is package-private in AppAuth 0.11.1, so `state` is read here.
  fun endSession(request: EndSessionRequest, uri: Uri): RedirectOutcome =
    parse {
      val state = uri.getQueryParameter(STATE)
      if (uri.getQueryParameter(AuthorizationException.PARAM_ERROR) != null) {
        val error = Failures.redirectError(AuthorizationException.fromOAuthRedirect(uri))
        RedirectOutcome.Redirect(error, state, state == request.state, iss = null, requestPolicy = null, result = null)
      } else {
        val response = EndSessionResponse.Builder(request).setState(state).build()
        RedirectOutcome.Redirect(
          error = null,
          state = state,
          stateMatches = state == request.state,
          iss = null,
          requestPolicy = null,
          result = ResultMaps.endSession(response.fields()),
          response = response,
        )
      }
    }

  private inline fun parse(redirect: () -> RedirectOutcome): RedirectOutcome =
    try {
      redirect()
    } catch (error: Exception) {
      RedirectOutcome.Failed(RedirectError(Failures.RUN_TIME_EXCEPTION, error.message, error))
    }
}
