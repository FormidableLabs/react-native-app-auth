package com.rnappauth.protocol

import net.openid.appauth.browser.BrowserDescriptor
import net.openid.appauth.browser.Browsers
import org.junit.Assert.assertFalse
import org.junit.Test

class AppAuthConfigurationTest {
  // A matched browser makes AuthorizationService bind the Custom Tabs service, which a token call never uses.
  @Test
  fun tokenCallsMatchNoBrowser() {
    val matcher = AppAuthRequests.appAuthConfiguration(ConnectionOptions(emptyMap(), 15_000, false), replies = TokenReplies).browserMatcher
    val chrome = BrowserDescriptor(Browsers.Chrome.PACKAGE_NAME, Browsers.Chrome.SIGNATURE_SET, "156.0", true)
    assertFalse(matcher.matches(chrome))
    assertFalse(matcher.matches(chrome.changeUseCustomTab(false)))
  }
}
