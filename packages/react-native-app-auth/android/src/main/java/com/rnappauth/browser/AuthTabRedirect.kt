package com.rnappauth.browser

import java.net.URI

/** How the Auth Tab is told which redirect ends the flow: a custom scheme, or an https host and path. */
sealed interface AuthTabRedirect {
  data class Scheme(val scheme: String) : AuthTabRedirect

  /** An App Link redirect; the browser verifies the app owns [host] before it returns. */
  data class Https(val host: String, val path: String) : AuthTabRedirect

  companion object {
    fun of(redirectUri: String): AuthTabRedirect {
      val uri = URI(redirectUri)
      val scheme = requireNotNull(uri.scheme) { "The redirect URL $redirectUri has no scheme" }
      return if (scheme.equals("https", ignoreCase = true)) {
        Https(requireNotNull(uri.host) { "The redirect URL $redirectUri has no host" }, uri.path.orEmpty().ifEmpty { "/" })
      } else {
        Scheme(scheme)
      }
    }
  }
}
