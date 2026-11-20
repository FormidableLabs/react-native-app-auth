package com.rnappauth.browser

import net.openid.appauth.browser.AnyBrowserMatcher
import net.openid.appauth.browser.BrowserMatcher
import net.openid.appauth.browser.VersionedBrowserMatcher

/** `androidAllowCustomBrowsers`: which browsers AppAuth may pick. */
internal object BrowserAllowList {
  private val MATCHERS: Map<String, BrowserMatcher> =
    mapOf(
      "chrome" to VersionedBrowserMatcher.CHROME_BROWSER,
      "chromeCustomTab" to VersionedBrowserMatcher.CHROME_CUSTOM_TAB,
      "firefox" to VersionedBrowserMatcher.FIREFOX_BROWSER,
      "firefoxCustomTab" to VersionedBrowserMatcher.FIREFOX_CUSTOM_TAB,
      "samsung" to VersionedBrowserMatcher.SAMSUNG_BROWSER,
      "samsungCustomTab" to VersionedBrowserMatcher.SAMSUNG_CUSTOM_TAB,
    )

  /**
   * Any browser when the list is absent or empty; otherwise the named ones. Unknown names are
   * skipped, so a list of only unknown names matches nothing (`browser_not_found`), as in 9.x.
   */
  fun matcher(names: List<String>?): BrowserMatcher {
    if (names.isNullOrEmpty()) return AnyBrowserMatcher.INSTANCE
    val allowed = names.mapNotNull(MATCHERS::get)
    return BrowserMatcher { descriptor -> allowed.any { it.matches(descriptor) } }
  }
}
