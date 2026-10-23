package com.rnappauth.browser

import net.openid.appauth.browser.AnyBrowserMatcher
import net.openid.appauth.browser.BrowserDescriptor
import net.openid.appauth.browser.Browsers
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserAllowListTest {
  private val chrome = BrowserDescriptor(Browsers.Chrome.PACKAGE_NAME, Browsers.Chrome.SIGNATURE_SET, "134.0", false)
  private val chromeTab = chrome.changeUseCustomTab(true)
  private val firefox = BrowserDescriptor(Browsers.Firefox.PACKAGE_NAME, Browsers.Firefox.SIGNATURE_SET, "130.0", false)

  @Test
  fun anyBrowserWithoutAList() {
    assertSame(AnyBrowserMatcher.INSTANCE, BrowserAllowList.matcher(null))
    assertSame(AnyBrowserMatcher.INSTANCE, BrowserAllowList.matcher(emptyList()))
  }

  @Test
  fun onlyTheNamedBrowsers() {
    val matcher = BrowserAllowList.matcher(listOf("chromeCustomTab"))
    assertTrue(matcher.matches(chromeTab))
    assertFalse(matcher.matches(chrome))
    assertFalse(matcher.matches(firefox))
    val both = BrowserAllowList.matcher(listOf("chrome", "firefox"))
    assertTrue(both.matches(chrome))
    assertTrue(both.matches(firefox))
  }

  @Test
  fun unknownNamesAreSkipped() {
    assertTrue(BrowserAllowList.matcher(listOf("opera", "firefox")).matches(firefox))
    assertFalse(BrowserAllowList.matcher(listOf("opera")).matches(chrome))
  }
}
