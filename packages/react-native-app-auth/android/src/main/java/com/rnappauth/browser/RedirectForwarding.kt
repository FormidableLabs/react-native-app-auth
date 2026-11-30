package com.rnappauth.browser

import java.io.ByteArrayOutputStream
import java.net.URLDecoder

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
   * and fragment do not count. Both URLs are split as `android.net.Uri` splits them, the way the
   * launch reads the redirect URL, so every redirect URL a launch accepts can match its callback; a
   * URL with no scheme matches nothing. For http and https an empty path is `/`, as the browser
   * sends it. Two differences from iOS, both stricter: dot segments are not resolved, and a URL with
   * no `/` after the scheme (`com.example:callback`) must match up to its query, where iOS compares
   * nothing.
   */
  internal fun sameEndpoint(url: String, redirectUrl: String): Boolean {
    val a = endpoint(url) ?: return false
    val b = endpoint(redirectUrl) ?: return false
    return a == b
  }

  private data class Endpoint(
    val scheme: String,
    val opaque: String?,
    val userInfo: String?,
    val host: String?,
    val port: String?,
    val path: String,
  )

  // The parts of [url] that name the endpoint, split as android.net.Uri splits them: the scheme ends
  // at the first `:` (none before a `/`, `?` or `#`), the fragment at the first `#`, the query at the
  // first `?`, and the authority, after `//`, at the next `/`.
  private fun endpoint(url: String): Endpoint? {
    val colon = url.indexOf(':')
    if (colon <= 0 || url.substring(0, colon).any { it == '/' || it == '?' || it == '#' }) return null
    val scheme = url.substring(0, colon).lowercase()
    val part = url.substring(colon + 1).substringBefore('#').substringBefore('?')
    if (!part.startsWith("/")) return Endpoint(scheme, part, null, null, null, "")
    var authority: String? = null
    var path = part
    if (part.startsWith("//")) {
      val end = part.indexOf('/', 2).let { if (it < 0) part.length else it }
      authority = part.substring(2, end)
      path = part.substring(end)
    }
    val userInfo = authority?.takeIf { it.contains('@') }?.substringBeforeLast('@')
    val hostPort = authority?.substringAfterLast('@')
    val host: String?
    val port: String?
    if (hostPort != null && hostPort.startsWith("[")) {
      val close = hostPort.indexOf(']')
      host = if (close < 0) hostPort else hostPort.substring(0, close + 1)
      port = if (close < 0) null else hostPort.substring(close + 1).removePrefix(":")
    } else {
      host = hostPort?.substringBefore(':')
      port = hostPort?.takeIf { it.contains(':') }?.substringAfter(':')
    }
    if ((scheme == "http" || scheme == "https") && authority != null && path.isEmpty()) path = "/"
    val decoded = decode(path).let { if (it.length > 1) it.removeSuffix("/") else it }
    return Endpoint(scheme, null, userInfo?.let(::decode), host, port?.ifEmpty { null }, decoded)
  }

  // Percent-decodes [value] as UTF-8; `+` stays. A broken escape stays as it is.
  private fun decode(value: String): String {
    if (!value.contains('%')) return value
    val bytes = ByteArrayOutputStream()
    var i = 0
    while (i < value.length) {
      if (value[i] == '%' && i + 2 < value.length && isHex(value[i + 1]) && isHex(value[i + 2])) {
        bytes.write(value.substring(i + 1, i + 3).toInt(16))
        i += 3
      } else {
        val end = i + Character.charCount(value.codePointAt(i))
        bytes.write(value.substring(i, end).toByteArray(Charsets.UTF_8))
        i = end
      }
    }
    return bytes.toString("UTF-8")
  }

  private fun isHex(c: Char) = c in '0'..'9' || c in 'a'..'f' || c in 'A'..'F'

  private const val STATE = "state"
}
