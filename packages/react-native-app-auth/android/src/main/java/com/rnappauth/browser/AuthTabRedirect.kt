package com.rnappauth.browser

import com.rnappauth.core.AppAuthCore
import com.rnappauth.flow.Failure

/** How the Auth Tab is told which redirect ends the flow: a custom scheme, or an https host and path. */
internal sealed interface AuthTabRedirect {
  data class Scheme(val scheme: String) : AuthTabRedirect

  /** An App Link redirect; the browser verifies the app owns [host] before it returns. */
  data class Https(val host: String, val path: String) : AuthTabRedirect

  companion object {
    /**
     * How the Auth Tab takes [redirectUri], or null when it cannot. The scheme is the text before the
     * first colon, as `android.net.Uri` reads it, so any redirect the Custom Tabs path accepts is
     * accepted here; a colon after a `/`, `?` or `#` is not a scheme separator. An https redirect also
     * needs a host, and its path defaults to `/`.
     */
    fun of(redirectUri: String): AuthTabRedirect? {
      val colon = redirectUri.indexOf(':')
      val scheme = if (colon > 0) redirectUri.substring(0, colon) else return null
      if (scheme.any { it == '/' || it == '?' || it == '#' }) return null
      if (!scheme.equals("https", ignoreCase = true)) return Scheme(scheme)
      val rest = redirectUri.substring(colon + 1)
      if (!rest.startsWith("//")) return null
      val authorityEnd = rest.indexOfAny(charArrayOf('/', '?', '#'), startIndex = 2).let { if (it < 0) rest.length else it }
      val authority = rest.substring(2, authorityEnd).substringAfterLast('@')
      // An IPv6 literal keeps its brackets; otherwise the port goes.
      val host = if (authority.startsWith("[")) authority.substring(0, authority.indexOf(']') + 1) else authority.substringBefore(':')
      if (host.isEmpty()) return null
      val path = rest.substring(authorityEnd).substringBefore('#').substringBefore('?')
      return Https(host, path.ifEmpty { "/" })
    }

    /** The rejection when the Auth Tab cannot take [redirectUri]. */
    fun unsupported(redirectUri: String): Failure =
      Failure(
        AppAuthCore.CONFIGURATION_ERROR,
        "The Auth Tab cannot return to the redirect $redirectUri: it needs a scheme, and an https redirect needs a host.",
      )
  }
}
