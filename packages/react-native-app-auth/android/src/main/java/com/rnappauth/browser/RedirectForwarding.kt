package com.rnappauth.browser

import java.net.URI
import java.net.URLDecoder
import java.net.URISyntaxException

/** The launch that owns the browser step: the `state` its request carries and its redirect URL. */
internal data class AwaitedRedirect(val state: String, val redirectUrl: String?)

/**
 * Whether RNAppAuthRedirectActivity forwards a redirect to RNAppAuthActivity. Forwarding brings
 * that activity to the top with CLEAR_TOP, which closes the browser above it, and the activity
 * settles the launch it holds with whatever URL it gets. So while a flow owns the browser step:
 * - a redirect that carries that launch's `state`, once, is forwarded;
 * - a redirect with no `state` to the launch's redirect URL (scheme, authority and path, as
 *   AppAuth-iOS compares them) is forwarded, and the flow rejects it: the provider's `error`, or a
 *   state mismatch, as on the Auth Tab path;
 * - anything else, such as a late redirect of a cancelled sign-in, is dropped and the flow keeps
 *   waiting.
 * iOS resumes a session the same way. With no such flow (the process died or JS reloaded while the
 * browser was open) every redirect is forwarded, so the result reaches the stash for
 * `resumePendingAuthorize()`.
 */
internal object RedirectForwarding {
  /** [states]: the redirect's `state` query values. [redirect]: its URL. [awaited]: the owning launch, if any. */
  fun forward(states: List<String>, redirect: String, awaited: AwaitedRedirect?): Boolean =
    when {
      awaited == null -> true
      states == listOf(awaited.state) -> true
      states.isEmpty() -> awaited.redirectUrl != null && sameEndpoint(redirect, awaited.redirectUrl)
      else -> false
    }

  /**
   * The `state` values of a redirect's [encodedQuery], read as form-urlencoded (`+` is a space), as
   * `Uri.getQueryParameter` reads them for RedirectParsing and AppAuth. `Uri.getQueryParameters`
   * keeps `+`. A value with a broken escape stays as it is, so it matches no launch's state.
   */
  fun states(encodedQuery: String?): List<String> =
    encodedQuery.orEmpty().split('&').mapNotNull { pair ->
      val name = pair.substringBefore('=')
      if (formDecode(name) != STATE || name == pair) null else formDecode(pair.substringAfter('='))
    }

  private fun formDecode(value: String): String =
    try {
      URLDecoder.decode(value, "UTF-8")
    } catch (error: IllegalArgumentException) {
      value
    }

  /** Same scheme (any case), authority and path; the query and fragment do not count. */
  internal fun sameEndpoint(url: String, redirectUrl: String): Boolean {
    val a = endpoint(url) ?: return false
    val b = endpoint(redirectUrl) ?: return false
    return a.first.equals(b.first, ignoreCase = true) && a.second == b.second
  }

  // The scheme, and what follows it up to the query or fragment.
  private fun endpoint(url: String): Pair<String, String>? =
    try {
      val uri = URI(url)
      val scheme = uri.scheme ?: return null
      val rest = if (uri.isOpaque) uri.rawSchemeSpecificPart.substringBefore('?') else "//${uri.rawAuthority.orEmpty()}${uri.rawPath.orEmpty()}"
      scheme to rest
    } catch (error: URISyntaxException) {
      null
    }

  private const val STATE = "state"
}
