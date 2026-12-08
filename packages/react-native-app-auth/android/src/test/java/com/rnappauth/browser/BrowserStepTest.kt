package com.rnappauth.browser

import androidx.browser.auth.AuthTabIntent
import com.rnappauth.flow.Failure
import com.rnappauth.flow.RedirectOutcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The decisions of the browser step that need no device: path, result codes, receivers, redirect split. */
class BrowserStepTest {
  /** Failure has identity equality; its code and message are what reaches JS. */
  private fun text(failure: Failure?) = failure?.let { it.code to it.message }

  private fun select(useAuthTab: Boolean = true, trustedWebActivity: Boolean = false, forceCustomTabs: Boolean = false, supported: () -> Boolean) =
    BrowserPath.select(useAuthTab, trustedWebActivity, forceCustomTabs, supported)

  @Test
  fun customTabsWhenTheAppTurnsTheAuthTabOff() {
    var asked = false
    assertEquals(BrowserPath.CustomTabs, select(useAuthTab = false) { asked = true; true })
    assertFalse("support is not checked when it does not matter", asked)
  }

  @Test
  fun authTabWhenOnAndSupported() {
    assertEquals(BrowserPath.AuthTab, select { true })
  }

  @Test
  fun customTabsWhenTheBrowserHasNoAuthTab() {
    assertEquals(BrowserPath.CustomTabs, select { false })
  }

  @Test
  fun theDebugSwitchForcesCustomTabs() {
    assertEquals(BrowserPath.CustomTabs, select(forceCustomTabs = true) { true })
  }

  @Test
  fun aTrustedWebActivityKeepsCustomTabs() {
    var asked = false
    assertEquals(BrowserPath.CustomTabs, select(trustedWebActivity = true) { asked = true; true })
    assertFalse("support is not checked when it does not matter", asked)
  }

  @Test
  fun theReceiverCheckRunsOnBothPaths() {
    val legacy = listOf(RedirectReceivers.LEGACY_RECEIVER, RedirectReceivers.RECEIVER)
    for (path in BrowserPath.values()) {
      for (receivers in listOf(legacy, emptyList(), listOf("com.example.MainActivity"))) {
        val checked = BrowserPath.check(path, "com.example:/cb", receivers)
        assertTrue("$path with $receivers", checked is LaunchCheck.Rejected)
        assertEquals(text(RedirectReceivers.check("com.example:/cb", receivers)), text((checked as LaunchCheck.Rejected).failure))
      }
    }
  }

  @Test
  fun aGoodReceiverGoesAheadWithTheRedirectForThePath() {
    val ours = listOf(RedirectReceivers.RECEIVER)
    assertEquals(LaunchCheck.Ready(authTab = null), BrowserPath.check(BrowserPath.CustomTabs, "com.example:/cb", ours))
    assertEquals(LaunchCheck.Ready(AuthTabRedirect.Scheme("com.example")), BrowserPath.check(BrowserPath.AuthTab, "com.example:/cb", ours))
  }

  @Test
  fun theReceiverCheckComesBeforeTheAuthTabRedirectCheck() {
    val checked = BrowserPath.check(BrowserPath.AuthTab, "no-scheme", emptyList()) as LaunchCheck.Rejected
    assertEquals(text(RedirectReceivers.check("no-scheme", emptyList())), text(checked.failure))
    val unsupported = BrowserPath.check(BrowserPath.AuthTab, "no-scheme", listOf(RedirectReceivers.RECEIVER)) as LaunchCheck.Rejected
    assertEquals(text(AuthTabRedirect.unsupported("no-scheme")), text(unsupported.failure))
  }

  private val parsed = RedirectOutcome.Redirect(null, "s", true, null, null, result = "code")

  private fun outcome(code: Int, hasUri: Boolean = false) = AuthTabResults.outcome(code, hasUri) { parsed }

  @Test
  fun anOkResultWithARedirectIsParsed() {
    assertTrue(outcome(AuthTabIntent.RESULT_OK, hasUri = true) === parsed)
  }

  @Test
  fun anOkResultWithoutARedirectFails() {
    val failed = outcome(AuthTabIntent.RESULT_OK) as RedirectOutcome.Failed
    assertNull("takes the flow's fallback code", failed.error.code)
  }

  @Test
  fun aClosedAuthTabIsAUserCancel() {
    assertTrue(outcome(AuthTabIntent.RESULT_CANCELED) is RedirectOutcome.UserCancelled)
  }

  @Test
  fun verificationFailuresFailTheFlowWithTheirName() {
    val failed = outcome(AuthTabIntent.RESULT_VERIFICATION_FAILED) as RedirectOutcome.Failed
    assertNull(failed.error.code)
    assertTrue(failed.error.message!!.contains("RESULT_VERIFICATION_FAILED"))
    val timedOut = outcome(AuthTabIntent.RESULT_VERIFICATION_TIMED_OUT) as RedirectOutcome.Failed
    assertNull(timedOut.error.code)
    assertTrue(timedOut.error.message!!.contains("RESULT_VERIFICATION_TIMED_OUT"))
  }

  @Test
  fun unknownCodesFailTheFlow() {
    for (code in listOf(AuthTabIntent.RESULT_UNKNOWN_CODE, 42)) {
      val failed = outcome(code, hasUri = true) as RedirectOutcome.Failed
      assertNull(failed.error.code)
    }
  }

  @Test
  fun theRedirectMustReachOurReceiver() {
    assertNull(RedirectReceivers.check("com.example:/cb", listOf(RedirectReceivers.RECEIVER)))
  }

  @Test
  fun theLegacyReceiverIsRejectedWithTheFix() {
    for (receivers in listOf(listOf(RedirectReceivers.LEGACY_RECEIVER), listOf(RedirectReceivers.LEGACY_RECEIVER, RedirectReceivers.RECEIVER))) {
      val failure = RedirectReceivers.check("com.example:/cb", receivers)!!
      assertEquals("configuration_error", failure.code)
      assertTrue(failure.message!!.contains("com.rnappauth.RNAppAuthRedirectActivity"))
      assertTrue(failure.message!!.contains("tools:node=\"replace\""))
    }
  }

  @Test
  fun noReceiverIsRejectedWithTheFix() {
    for (receivers in listOf(emptyList(), listOf("com.example.MainActivity"))) {
      val failure = RedirectReceivers.check("com.example:/cb", receivers)!!
      assertEquals("configuration_error", failure.code)
      assertTrue(failure.message!!.contains("appAuthRedirectScheme"))
    }
  }

  @Test
  fun aCustomSchemeRedirectGoesToTheAuthTabAsItsScheme() {
    assertEquals(AuthTabRedirect.Scheme("io.identityserver.demo"), AuthTabRedirect.of("io.identityserver.demo:/oauthredirect"))
    assertEquals(AuthTabRedirect.Scheme("com.example"), AuthTabRedirect.of("com.example://callback?x=1"))
  }

  @Test
  fun anHttpsRedirectGoesToTheAuthTabAsHostAndPath() {
    assertEquals(AuthTabRedirect.Https("auth.example.com", "/callback"), AuthTabRedirect.of("https://auth.example.com/callback?x=1"))
    assertEquals(AuthTabRedirect.Https("auth.example.com", "/"), AuthTabRedirect.of("https://auth.example.com"))
    assertEquals(AuthTabRedirect.Https("auth.example.com", "/cb"), AuthTabRedirect.of("https://user@auth.example.com:8443/cb#x"))
  }

  @Test
  fun anyRedirectWithASchemeGoesToTheAuthTabAsCustomTabsTakesIt() {
    // java.net.URI threw on these, in the activity, and the app crashed.
    assertEquals(AuthTabRedirect.Scheme("com.example.app"), AuthTabRedirect.of("com.example.app:/cb|x"))
    assertEquals(AuthTabRedirect.Scheme("com.example.app"), AuthTabRedirect.of("com.example.app:/oauth2redirect"))
    assertEquals(AuthTabRedirect.Scheme("com.example.app"), AuthTabRedirect.of("com.example.app:/cb path?x={y}"))
    assertEquals(AuthTabRedirect.Https("host", "/"), AuthTabRedirect.of("HTTPS://host"))
  }

  @Test
  fun aRedirectTheAuthTabCannotTakeIsRejectedNamingIt() {
    for (redirect in listOf("https:/cb", "callback", "https://", "https:///cb", ":cb", "/cb:x")) {
      assertNull(redirect, AuthTabRedirect.of(redirect))
    }
    val failure = AuthTabRedirect.unsupported("https:/cb")
    assertEquals("configuration_error", failure.code)
    assertTrue(failure.message!!.contains("https:/cb"))
  }
}
