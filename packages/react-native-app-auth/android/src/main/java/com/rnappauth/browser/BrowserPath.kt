package com.rnappauth.browser

import com.rnappauth.flow.Failure

/** How the browser step runs. */
internal enum class BrowserPath {
  /** Chrome's Auth Tab: the browser returns the redirect to the activity that launched it. */
  AuthTab,

  /** A Custom Tab (or a plain browser): the redirect arrives through RNAppAuthRedirectActivity. */
  CustomTabs,
  ;

  companion object {
    /**
     * Auth Tab when `androidUseAuthTab` is on (the default), the login is not a Trusted Web Activity
     * (only a Custom Tab can be one), the browser supports it and the debug switch that forces Custom
     * Tabs is off; Custom Tabs otherwise. [authTabSupported] is only asked when the answer matters.
     */
    fun select(
      useAuthTab: Boolean,
      trustedWebActivity: Boolean,
      forceCustomTabs: Boolean,
      authTabSupported: () -> Boolean,
    ): BrowserPath = if (useAuthTab && !trustedWebActivity && !forceCustomTabs && authTabSupported()) AuthTab else CustomTabs

    /**
     * The checks before any browser opens. The redirect receivers are checked on both paths, so a
     * manifest that only works with the Auth Tab fails on every device, not only on those that fall
     * back to Custom Tabs. On the Auth Tab path the redirect must also be one the Auth Tab can take.
     */
    fun check(path: BrowserPath, redirectUri: String, receivers: List<String>): LaunchCheck {
      RedirectReceivers.check(redirectUri, receivers)?.let { return LaunchCheck.Rejected(it) }
      return when (path) {
        CustomTabs -> LaunchCheck.Ready(authTab = null)
        AuthTab ->
          AuthTabRedirect.of(redirectUri)?.let { LaunchCheck.Ready(it) }
            ?: LaunchCheck.Rejected(AuthTabRedirect.unsupported(redirectUri))
      }
    }
  }
}

/** What the checks before launch decided: the rejection, or the go-ahead with the Auth Tab's form of the redirect (null on Custom Tabs). */
internal sealed interface LaunchCheck {
  data class Rejected(val failure: Failure) : LaunchCheck

  data class Ready(val authTab: AuthTabRedirect?) : LaunchCheck
}
