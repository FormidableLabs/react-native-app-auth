package com.rnappauth.browser

/** How the browser step runs. */
enum class BrowserPath {
  /** Chrome's Auth Tab: the browser returns the redirect to the activity that launched it. */
  AuthTab,

  /** A Custom Tab (or a plain browser): the redirect arrives through RNAppAuthRedirectActivity. */
  CustomTabs,
  ;

  companion object {
    /**
     * Auth Tab when the app asked for it (`androidUseAuthTab`, opt-in), the browser supports it
     * and the debug switch that forces Custom Tabs is off; Custom Tabs otherwise. [authTabSupported]
     * is only asked when the answer matters.
     */
    fun select(useAuthTab: Boolean, forceCustomTabs: Boolean, authTabSupported: () -> Boolean): BrowserPath =
      if (useAuthTab && !forceCustomTabs && authTabSupported()) AuthTab else CustomTabs
  }
}
