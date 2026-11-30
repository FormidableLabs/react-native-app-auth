package com.rnappauth.browser

import org.junit.Assert.assertEquals
import org.junit.Test

class RedirectForwardingTest {
  private val awaited = AwaitedRedirect("s", "com.example:/callback", browserOpen = true)

  @Test
  fun withNoFlowEveryRedirectGoesOn() {
    assertEquals(true, RedirectForwarding.forward(listOf("any"), "com.example:/callback?state=any", null))
    assertEquals(true, RedirectForwarding.forward(emptyList(), "com.example:/other", null))
  }

  @Test
  fun nothingGoesOnBeforeTheLaunchsBrowserOpens() {
    val opening = awaited.copy(browserOpen = false)
    assertEquals(false, RedirectForwarding.forward(listOf("s"), "com.example:/callback?code=c&state=s", opening))
    assertEquals(false, RedirectForwarding.forward(emptyList(), "com.example:/callback", opening))
    assertEquals(false, RedirectForwarding.forward(listOf("s"), "com.example:/other?state=s", AwaitedRedirect("s", null, browserOpen = false)))
  }

  @Test
  fun theLaunchsOwnStateGoesOnOnce() {
    assertEquals(true, RedirectForwarding.forward(listOf("s"), "com.example:/callback?code=c&state=s", awaited))
    assertEquals(false, RedirectForwarding.forward(listOf("s", "s"), "com.example:/callback?state=s&state=s", awaited))
    assertEquals(false, RedirectForwarding.forward(listOf("other"), "com.example:/callback?code=c&state=other", awaited))
    assertEquals(false, RedirectForwarding.forward(listOf("other", "s"), "com.example:/callback?state=other&state=s", awaited))
    assertEquals(false, RedirectForwarding.forward(listOf(""), "com.example:/callback?code=c&state=", awaited))
  }

  @Test
  fun aRedirectWithTheLaunchsStateGoesOnOnlyToTheLaunchsRedirectUrl() {
    val rows =
      listOf(
        "com.example:/callback?code=c&state=s" to true,
        "com.example:/callback/?code=c&state=s" to true,
        "com.example:/other?code=c&state=s" to false,
        "com.example:/callback/more?code=c&state=s" to false,
        "com.example://callback?code=c&state=s" to false,
        "com.other:/callback?code=c&state=s" to false,
      )
    for ((url, forwarded) in rows) {
      assertEquals(url, forwarded, RedirectForwarding.forward(listOf("s"), url, awaited))
    }
    assertEquals(true, RedirectForwarding.forward(listOf("s"), "com.example:/other?state=s", AwaitedRedirect("s", null, browserOpen = true)))
  }

  @Test
  fun aStatelessRedirectGoesOnOnlyToTheLaunchsRedirectUrl() {
    val rows =
      listOf(
        "com.example:/callback" to true,
        "com.example:/callback?error=access_denied" to true,
        "COM.EXAMPLE:/callback?code=c" to true,
        "com.example:/callback#fragment" to true,
        "com.example:/other" to false,
        "com.example:/callback/more" to false,
        "com.example://callback" to false,
        "com.other:/callback" to false,
        "com.example:callback" to false,
        "not a url" to false,
      )
    for ((url, forwarded) in rows) {
      assertEquals(url, forwarded, RedirectForwarding.forward(emptyList(), url, awaited))
    }
    assertEquals(false, RedirectForwarding.forward(emptyList(), "com.example:/callback", AwaitedRedirect("s", null, browserOpen = true)))
  }

  @Test
  fun theRedirectUrlComparesSchemeAuthorityAndPath() {
    val rows =
      listOf(
        Triple("https://app.example/auth/callback?code=c", "https://app.example/auth/callback", true),
        Triple("HTTPS://app.example/auth/callback", "https://app.example/auth/callback", true),
        Triple("https://app.example:8443/auth/callback", "https://app.example/auth/callback", false),
        Triple("https://other.example/auth/callback", "https://app.example/auth/callback", false),
        Triple("https://app.example/auth/callback/", "https://app.example/auth/callback", true),
        Triple("https://app.example/auth/callback//", "https://app.example/auth/callback", false),
        Triple("https://app.example/auth/call%62ack", "https://app.example/auth/callback", true),
        Triple("https://app.example/auth%2Fcallback", "https://app.example/auth/callback", false),
        Triple("https://App.Example/auth/callback", "https://app.example/auth/callback", false),
        Triple("https://user@app.example/auth/callback", "https://app.example/auth/callback", false),
        Triple("com.example://host/path/", "com.example://host/path", true),
        Triple("com.example://Host/path", "com.example://host/path", false),
        Triple("com.example://host", "com.example://host/", false),
        Triple("com.example:/callback/", "com.example:/callback", true),
        Triple("com.example:callback?x=1", "com.example:callback", true),
        Triple("com.example:other", "com.example:callback", false),
      )
    for ((url, redirectUrl, same) in rows) {
      assertEquals("$url vs $redirectUrl", same, RedirectForwarding.sameEndpoint(url, redirectUrl))
    }
  }

  @Test
  fun thePortComparesAsANumber() {
    val rows =
      listOf(
        Triple("https://app.example:08443/cb", "https://app.example:8443/cb", true),
        Triple("https://app.example:8443/cb", "https://app.example:08443/cb", true),
        Triple("https://[::1]:08443/cb", "https://[::1]:8443/cb", true),
        Triple("https://app.example:00/cb", "https://app.example:0/cb", true),
        Triple("https://app.example:099999/cb", "https://app.example:99999/cb", true),
        Triple("https://app.example:8443/cb", "https://app.example:8444/cb", false),
        Triple("https://app.example/cb", "https://app.example:443/cb", false),
        Triple("https://app.example:/cb", "https://app.example/cb", true),
        Triple("https://app.example:abc/cb", "https://app.example:abc/cb", false),
        Triple("https://app.example:+80/cb", "https://app.example:80/cb", false),
      )
    for ((url, redirectUrl, same) in rows) {
      assertEquals("$url vs $redirectUrl", same, RedirectForwarding.sameEndpoint(url, redirectUrl))
    }
  }

  @Test
  fun everyRedirectUrlTheLaunchAcceptsMatchesItsOwnCallback() {
    // The launch reads the redirect URL as android.net.Uri does, which accepts these.
    val rows =
      listOf(
        "com.example.app:/cb|x" to listOf("com.example.app:/cb|x?code=c&state=s", "com.example.app:/cb%7Cx?code=c&state=s", "com.example.app:/cb%7cx"),
        "com.example.app:/cb path?x={y}" to listOf("com.example.app:/cb path?code=c&state=s", "com.example.app:/cb%20path?code=c&state=s"),
        "com.example.app:/oauth2redirect" to listOf("com.example.app:/oauth2redirect?code=c&state=s"),
        "HTTPS://host" to listOf("https://host/?code=c&state=s", "https://host?code=c&state=s"),
        "https://user@auth.example.com:8443/cb#x" to listOf("https://user@auth.example.com:8443/cb?code=c&state=s"),
      )
    for ((redirectUrl, callbacks) in rows) {
      val awaited = AwaitedRedirect("s", redirectUrl, browserOpen = true)
      for (url in callbacks) {
        assertEquals("$url vs $redirectUrl", true, RedirectForwarding.sameEndpoint(url, redirectUrl))
        assertEquals("$url with the state", true, RedirectForwarding.forward(listOf("s"), url, awaited))
        assertEquals("$url with no state", true, RedirectForwarding.forward(emptyList(), url, awaited))
      }
      assertEquals("another path vs $redirectUrl", false, RedirectForwarding.forward(listOf("s"), "com.example.app:/other?state=s", awaited))
    }
  }

  @Test
  fun theReceiverReadsStateAsFormUrlencoded() {
    val redirect = "com.example:/callback?code=c&state=a+b"
    assertEquals(true, RedirectForwarding.forward(RedirectForwarding.states("code=c&state=a+b"), redirect, AwaitedRedirect("a b", null, browserOpen = true)))
    val rows =
      listOf(
        null to emptyList(),
        "" to emptyList(),
        "code=c" to emptyList(),
        "state" to emptyList(),
        "state=" to listOf(""),
        "state=a%2Bb" to listOf("a+b"),
        "state=%C3%A9t%C3%A9" to listOf("\u00e9t\u00e9"),
        "st%61te=s" to listOf("s"),
        "state=s&state=t" to listOf("s", "t"),
        "state=a=b" to listOf("a=b"),
        "state=50%" to listOf("50%"),
      )
    for ((query, states) in rows) {
      assertEquals("$query", states, RedirectForwarding.states(query))
    }
  }
}
