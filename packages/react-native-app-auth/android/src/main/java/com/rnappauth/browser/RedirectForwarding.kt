package com.rnappauth.browser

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
 * `state` decides). With no `state` the flow rejects it with the state mismatch, also when it
 * carries the provider's `error`, as on the Auth Tab path. Anything else, such as another
 * path on the same scheme or a late redirect of a cancelled sign-in, is dropped and the flow keeps
 * waiting. iOS resumes a session by the same rule, except for the path differences [sameEndpoint]
 * lists. With no such flow (the process died or JS reloaded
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
   * same scheme (any case), user, password, host (case kept), port and path, with one trailing
   * slash dropped from the path; the query and fragment do not count. The port is a number
   * (`:08443` is `:8443`), and no port is not `:443`. Both URLs are split as
   * `android.net.Uri` splits them, the way the launch reads the redirect URL, so every redirect URL a
   * launch accepts can match its callback; a URL with no scheme matches nothing. For http and https
   * an empty path is `/`, as the browser sends it. The user and the path are compared in one encoded
   * form: an escaped unreserved character is the character (`%62` is `b`), any other escape stays an
   * escape in upper case (`%2F` is not `/`), and a character a URI does not allow is escaped (`|` is
   * `%7C`). Three differences from iOS, all stricter: iOS compares the decoded `NSURL.path`, so there
   * `%2F` is `/`; dot segments are not resolved; and a URL with no `/` after the scheme
   * (`com.example:callback`) must match up to its query, where iOS compares nothing.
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
    // A port is its decimal value, with no limit (iOS reads `:99999` too). Any other port text
    // matches nothing, as iOS cannot read such a URL.
    val portNumber = port?.ifEmpty { null }?.let { digits ->
      if (digits.any { it !in '0'..'9' }) return null
      digits.trimStart('0').ifEmpty { "0" }
    }
    if ((scheme == "http" || scheme == "https") && authority != null && path.isEmpty()) path = "/"
    val normalized = normalize(path).let { if (it.length > 1) it.removeSuffix("/") else it }
    return Endpoint(scheme, null, userInfo?.let(::normalize), host, portNumber, normalized)
  }

  // [value] in one encoded form: escaped unreserved characters decoded, other escapes in upper
  // case, and every character outside the URI set (a `%` that starts no escape among them) escaped
  // as UTF-8.
  private fun normalize(value: String): String {
    val out = StringBuilder()
    var i = 0
    while (i < value.length) {
      if (value[i] == '%' && i + 2 < value.length && isHex(value[i + 1]) && isHex(value[i + 2])) {
        val byte = value.substring(i + 1, i + 3).toInt(16)
        if (byte < 0x80 && byte.toChar() in UNRESERVED) out.append(byte.toChar()) else out.append(escape(byte))
        i += 3
      } else {
        val end = i + Character.charCount(value.codePointAt(i))
        val text = value.substring(i, end)
        if (end == i + 1 && (text[0] in UNRESERVED || text[0] in RESERVED)) {
          out.append(text)
        } else {
          text.toByteArray(Charsets.UTF_8).forEach { out.append(escape(it.toInt() and 0xFF)) }
        }
        i = end
      }
    }
    return out.toString()
  }

  private fun escape(byte: Int) = "%" + byte.toString(16).uppercase().padStart(2, '0')

  private fun isHex(c: Char) = c in '0'..'9' || c in 'a'..'f' || c in 'A'..'F'

  private const val STATE = "state"
  private const val UNRESERVED = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~"
  private const val RESERVED = ":/?#[]@!$&'()*+,;="
}
