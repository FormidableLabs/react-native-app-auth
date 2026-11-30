package com.rnappauth.browser

import java.net.URI
import java.net.URLDecoder
import java.net.URISyntaxException

/**
 * The launch that owns the browser step: the `state` its request carries, its redirect URL, and
 * whether its browser has opened. Before it has (a Trusted Web Activity launch waits up to a second
 * for the browser's session), the `state` is not out yet.
 */
internal data class AwaitedRedirect(val state: String, val redirectUrl: String?, val browserOpen: Boolean)

/**
 * Whether RNAppAuthRedirectActivity forwards a redirect to RNAppAuthActivity. Forwarding brings
 * that activity to the top with CLEAR_TOP, which closes the browser above it, and the activity
 * settles the launch it holds with whatever URL it gets. So while a flow owns the browser step,
 * nothing is forwarded before the launch's browser has opened, since no redirect can be its own yet.
 * After that only a redirect to the launch's redirect URL ([sameEndpoint]) is forwarded, and only
 * when it carries that launch's `state`, once, or no `state` (with no known redirect URL, only the
 * `state` decides). With no `state` the flow rejects it: the provider's `error`, or a state
 * mismatch, as on the Auth Tab path. Anything else, such as another
 * path on the same scheme or a late redirect of a cancelled sign-in, is dropped and the flow keeps
 * waiting. iOS resumes a session the same way. With no such flow (the process died or JS reloaded
 * while the browser was open) every redirect is forwarded, so the result reaches the stash for
 * `resumePendingAuthorize()`; RNAppAuthActivity checks it against the launch's redirect URL.
 */
internal object RedirectForwarding {
  /** [states]: the redirect's `state` query values. [redirect]: its URL. [awaited]: the owning launch, if any. */
  fun forward(states: List<String>, redirect: String, awaited: AwaitedRedirect?): Boolean =
    when {
      awaited == null -> true
      !awaited.browserOpen -> false
      awaited.redirectUrl == null -> states == listOf(awaited.state)
      !sameEndpoint(redirect, awaited.redirectUrl) -> false
      else -> states.isEmpty() || states == listOf(awaited.state)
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

  /**
   * Whether [url] goes to [redirectUrl], as AppAuth-iOS decides for every URL it resumes with: the
   * same scheme (any case), user, password, host (case kept), port and path. The path is compared
   * decoded and with one trailing slash dropped, as Foundation's `NSURL.path` reads it; the query
   * and fragment do not count. Two differences from iOS, both stricter: dot segments are not
   * resolved, and a URL with no `/` after the scheme (`com.example:callback`) must match up to its
   * query, where iOS compares nothing.
   */
  internal fun sameEndpoint(url: String, redirectUrl: String): Boolean {
    val a = endpoint(url) ?: return false
    val b = endpoint(redirectUrl) ?: return false
    return a.first.equals(b.first, ignoreCase = true) && a.second == b.second
  }

  // The scheme, and what identifies the endpoint after it.
  private fun endpoint(url: String): Pair<String, List<Any?>>? =
    try {
      val uri = URI(url)
      val scheme = uri.scheme ?: return null
      val rest =
        if (uri.isOpaque) {
          listOf(uri.rawSchemeSpecificPart.substringBefore('?'))
        } else {
          val path = uri.path.orEmpty().let { if (it.length > 1) it.removeSuffix("/") else it }
          listOf(uri.userInfo, uri.host ?: uri.authority, uri.port, path)
        }
      scheme to rest
    } catch (error: URISyntaxException) {
      null
    }

  private const val STATE = "state"
}
