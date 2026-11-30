package com.rnappauth.browser

import android.net.Uri
import android.os.Bundle
import com.rnappauth.flow.FlowKind
import com.rnappauth.flow.RedirectError
import com.rnappauth.flow.RedirectOutcome
import com.rnappauth.protocol.Failures
import net.openid.appauth.AuthorizationManagementRequest
import net.openid.appauth.AuthorizationRequest
import net.openid.appauth.EndSessionRequest

/**
 * Everything RNAppAuthActivity needs for one flow, carried in its launch Intent and in its saved
 * state, so a recreated activity can still open nothing twice and parse the redirect against the
 * request that was sent. [request] is AppAuth's serialized request, which includes the service
 * configuration and the discovery document; [state] is its `state`, the flow's name in browser events.
 * [authTab] is how the Auth Tab takes the redirect, resolved by the launcher; null on Custom Tabs.
 */
internal class BrowserLaunch(
  val kind: FlowKind,
  val request: String,
  val state: String,
  val path: BrowserPath,
  val browserPackage: String,
  val customTab: Boolean,
  val ephemeral: Boolean,
  val trustedWebActivity: Boolean,
  val authTab: AuthTabRedirect?,
) {
  private val parsed: AuthorizationManagementRequest by lazy {
    when (kind) {
      FlowKind.Authorize -> AuthorizationRequest.jsonDeserialize(request)
      FlowKind.Logout -> EndSessionRequest.jsonDeserialize(request)
    }
  }

  /** The URL the browser opens. */
  fun browserUri(): Uri = parsed.toUri()

  /** Whether [uri] goes to the request's redirect URL, as the redirect receiver compares them. */
  fun isRedirect(uri: Uri): Boolean =
    try {
      RedirectForwarding.sameEndpoint(uri.toString(), redirectUri(parsed).toString())
    } catch (error: Exception) {
      // An unreadable request: [redirect] reports it.
      true
    }

  fun redirect(uri: Uri): RedirectOutcome =
    try {
      when (val request = parsed) {
        is AuthorizationRequest -> RedirectParsing.authorization(request, uri)
        is EndSessionRequest -> RedirectParsing.endSession(request, uri)
        else -> error("Unexpected request ${request.javaClass.name}")
      }
    } catch (error: Exception) {
      RedirectOutcome.Failed(RedirectError(Failures.RUN_TIME_EXCEPTION, error.message, error))
    }

  fun toBundle(): Bundle =
    Bundle().apply {
      putString(KIND, kind.name)
      putString(REQUEST, request)
      putString(STATE, state)
      putString(PATH, path.name)
      putString(BROWSER, browserPackage)
      putBoolean(CUSTOM_TAB, customTab)
      putBoolean(EPHEMERAL, ephemeral)
      putBoolean(TRUSTED_WEB_ACTIVITY, trustedWebActivity)
      when (authTab) {
        is AuthTabRedirect.Scheme -> putString(AUTH_TAB_SCHEME, authTab.scheme)
        is AuthTabRedirect.Https -> {
          putString(AUTH_TAB_HOST, authTab.host)
          putString(AUTH_TAB_PATH, authTab.path)
        }
        null -> Unit
      }
    }

  companion object {
    private const val KIND = "com.rnappauth.kind"
    private const val REQUEST = "com.rnappauth.request"
    private const val STATE = "com.rnappauth.state"
    private const val PATH = "com.rnappauth.path"
    private const val BROWSER = "com.rnappauth.browser"
    private const val CUSTOM_TAB = "com.rnappauth.customTab"
    private const val EPHEMERAL = "com.rnappauth.ephemeral"
    private const val TRUSTED_WEB_ACTIVITY = "com.rnappauth.trustedWebActivity"
    private const val AUTH_TAB_SCHEME = "com.rnappauth.authTabScheme"
    private const val AUTH_TAB_HOST = "com.rnappauth.authTabHost"
    private const val AUTH_TAB_PATH = "com.rnappauth.authTabPath"

    /** Where [request]'s browser step returns: the redirect URL, or the post-logout one. */
    fun redirectUri(request: AuthorizationManagementRequest): Uri =
      when (request) {
        is AuthorizationRequest -> request.redirectUri
        is EndSessionRequest -> requireNotNull(request.postLogoutRedirectUri) { "The logout has no postLogoutRedirectUrl" }
        else -> error("Unexpected request ${request.javaClass.name}")
      }

    /** The launch in [bundle], or null when it carries none (a redirect or a cancel). */
    fun from(bundle: Bundle?): BrowserLaunch? {
      val request = bundle?.getString(REQUEST) ?: return null
      return BrowserLaunch(
        kind = FlowKind.valueOf(requireNotNull(bundle.getString(KIND))),
        request = request,
        state = requireNotNull(bundle.getString(STATE)),
        path = BrowserPath.valueOf(requireNotNull(bundle.getString(PATH))),
        browserPackage = requireNotNull(bundle.getString(BROWSER)),
        customTab = bundle.getBoolean(CUSTOM_TAB),
        ephemeral = bundle.getBoolean(EPHEMERAL),
        trustedWebActivity = bundle.getBoolean(TRUSTED_WEB_ACTIVITY),
        authTab =
          bundle.getString(AUTH_TAB_SCHEME)?.let { AuthTabRedirect.Scheme(it) }
            ?: bundle.getString(AUTH_TAB_HOST)?.let { AuthTabRedirect.Https(it, requireNotNull(bundle.getString(AUTH_TAB_PATH))) },
      )
    }
  }
}
