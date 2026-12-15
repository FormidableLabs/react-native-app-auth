package com.rnappauth.core

import com.google.gson.JsonParser
import com.rnappauth.flow.Delivery
import com.rnappauth.flow.Failure
import com.rnappauth.flow.FlowKind
import com.rnappauth.flow.FlowState
import com.rnappauth.flow.IssuerPolicy
import com.rnappauth.flow.LaunchFailure
import com.rnappauth.flow.Probe
import com.rnappauth.flow.RedirectOutcome
import com.rnappauth.flow.Settlement
import com.rnappauth.protocol.ConnectionOptions
import com.rnappauth.recovery.RecoveryStash
import com.rnappauth.requests.AuthorizeRequest
import com.rnappauth.requests.CustomHeaders
import com.rnappauth.requests.LogoutRequest
import com.rnappauth.requests.PrefetchConfigurationRequest
import com.rnappauth.requests.RefreshRequest
import com.rnappauth.requests.RegisterRequest
import com.rnappauth.requests.ResumePendingAuthorizeRequest
import com.rnappauth.requests.RevokeRequest
import com.rnappauth.requests.ServiceConfigurationRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class AppAuthCoreTest {
  private val platform = FakePlatform()
  private val stash = RecoveryStash<Delivery> { it.token }
  private val core = AppAuthCore(platform, stash)

  // ---- I6: per-call isolation (#1138, and refresh changing a pending authorize) ----

  @Test
  fun headersBelongToTheCallThatSentThem() {
    // #1138: 9.x kept customHeaders in module fields, so a later call without headers sent the
    // earlier call's headers.
    core.refresh(refresh(customHeaders = CustomHeaders(null, mapOf("X-Tenant" to "a"), null)), Probe("first")::settle)
    core.refresh(refresh(customHeaders = null), Probe("second")::settle)
    core.register(register(customHeaders = null), Probe("register")::settle)

    assertEquals(mapOf("X-Tenant" to "a"), platform.refreshes[0].connection.headers)
    assertEquals(emptyMap<String, String>(), platform.refreshes[1].connection.headers)
    assertEquals(emptyMap<String, String>(), platform.registrations[0].connection.headers)
  }

  @Test
  fun aRefreshDuringAuthorizeDoesNotChangeTheExchange() {
    val authorize = Probe("authorize")
    core.authorize(
      authorize(
        customHeaders = CustomHeaders(null, mapOf("X-Call" to "authorize"), null),
        timeoutSeconds = 7.0,
        insecure = false,
        clientSecret = "authorize-secret",
        clientAuthMethod = "basic",
        additionalParameters = mapOf("audience" to "api", "prompt" to "login"),
      ),
      authorize::settle,
    )
    platform.present()
    core.refresh(
      refresh(
        customHeaders = CustomHeaders(null, mapOf("X-Call" to "refresh"), null),
        timeoutSeconds = 30.0,
        insecure = true,
        clientSecret = "refresh-secret",
        clientAuthMethod = "post",
      ),
      Probe("refresh")::settle,
    )
    platform.refreshes.single().done(Settlement.Success("refreshed"))
    core.onBrowserResult(redirect())

    assertEquals(
      ExchangeOptions(
        connection = ConnectionOptions(mapOf("X-Call" to "authorize"), 7000, allowInsecureHttp = false),
        clientSecret = "authorize-secret",
        clientAuthMethod = "basic",
        additionalParameters = mapOf("audience" to "api"),
      ),
      platform.exchanges.single().options,
    )
  }

  @Test
  fun additionalHeadersGoEverywhereAndCustomHeadersPerEndpoint() {
    core.authorize(
      authorize(
        customHeaders = CustomHeaders(mapOf("X-Endpoint" to "authorize"), mapOf("X-Endpoint" to "token", "X-Token" to "t"), null),
        additionalHeaders = mapOf("X-Every" to "e", "X-Endpoint" to "additional"),
      ),
      Probe("authorize")::settle,
    )
    platform.present()
    core.onBrowserResult(redirect())

    assertEquals(mapOf("X-Every" to "e", "X-Endpoint" to "authorize"), platform.fetches.single().connection.headers)
    assertEquals(
      mapOf("X-Every" to "e", "X-Endpoint" to "token", "X-Token" to "t"),
      platform.exchanges.single().options.connection.headers,
    )
  }

  @Test
  fun refreshAndRegisterDiscoverWithoutTheirEndpointHeaders() {
    val custom =
      CustomHeaders(
        mapOf("X-Endpoint" to "authorize"),
        mapOf("X-Endpoint" to "token", "X-Token" to "t"),
        mapOf("X-Endpoint" to "register", "X-Register" to "r"),
      )
    val additional = mapOf("X-Every" to "e", "X-Endpoint" to "additional")
    core.refresh(
      refresh(issuer = "https://refresh.example", customHeaders = custom, timeoutSeconds = 7.0, insecure = true)
        .copy(additionalHeaders = additional),
      Probe("refresh")::settle,
    )
    core.register(
      register(customHeaders = custom).copy(
        issuer = "https://register.example",
        additionalHeaders = additional,
        connectionTimeoutMillis = 7000.0,
        dangerouslyAllowInsecureHttpRequests = true,
      ),
      Probe("register")::settle,
    )

    assertEquals(listOf("https://refresh.example", "https://register.example"), platform.fetches.map { it.issuer })
    val discovery = ConnectionOptions(additional, 7000, true)
    assertEquals(listOf(discovery, discovery), platform.fetches.map { it.connection })
    assertEquals(
      ConnectionOptions(mapOf("X-Every" to "e", "X-Endpoint" to "token", "X-Token" to "t"), 7000, true),
      platform.refreshes.single().connection,
    )
    assertEquals(
      ConnectionOptions(mapOf("X-Every" to "e", "X-Endpoint" to "register", "X-Register" to "r"), 7000, true),
      platform.registrations.single().connection,
    )
  }

  @Test
  fun theExchangeUsesTheAuthorizeTimeout() {
    // 9.x ignored connectionTimeoutSeconds on the live exchange and used 15 s connect, 10 s read.
    core.authorize(authorize(timeoutSeconds = 3.0), Probe("authorize")::settle)
    platform.present()
    core.onBrowserResult(redirect())
    assertEquals(3000, platform.exchanges.single().options.connection.timeoutMillis)
  }

  @Test
  fun resumeUsesItsOwnRequestsOptions() {
    stash.offer(redirect())
    core.resumePendingAuthorize(
      ResumePendingAuthorizeRequest(
        customHeaders = CustomHeaders(mapOf("X-Authorize" to "no"), mapOf("X-Token" to "resume"), null),
        additionalHeaders = null,
        connectionTimeoutMillis = 5000.0,
        dangerouslyAllowInsecureHttpRequests = true,
        additionalParameters = mapOf("audience" to "api", "state" to "browser-only"),
        clientSecret = "resume-secret",
        clientAuthMethod = "post",
        skipCodeExchange = false,
      ),
      Probe("resume")::settle,
    )
    assertEquals(
      ExchangeOptions(ConnectionOptions(mapOf("X-Token" to "resume"), 5000, true), "resume-secret", "post", mapOf("audience" to "api")),
      platform.exchanges.single().options,
    )
  }

  // ---- Discovery cache and explicit endpoints ----

  @Test
  fun discoveryIsCachedPerIssuer() {
    core.refresh(refresh(), Probe("first")::settle)
    core.refresh(refresh(), Probe("second")::settle)
    core.refresh(refresh(issuer = "https://other.example"), Probe("other")::settle)
    assertEquals(listOf("https://issuer.example", "https://other.example"), platform.fetches.map { it.issuer })
    assertEquals("discovered:https://issuer.example", platform.refreshes[1].configuration.native)
  }

  @Test
  fun explicitEndpointsWinOverTheCache() {
    core.refresh(refresh(), Probe("discover")::settle)
    core.refresh(refresh(serviceConfiguration = endpoints()), Probe("explicit")::settle)
    assertEquals("explicit:https://explicit.example/authorize", platform.refreshes[1].configuration.native)
    assertEquals(1, platform.fetches.size)
  }

  @Test
  fun aDocumentAnInsecureCallFetchedIsNeverServedToASecureCall() {
    // The cache is keyed by issuer and insecure mode, so the secure call fetches over
    // https itself and fails, whichever insecure call filled the cache first.
    val issuer = "http://insecure.example"
    val insecureFirst =
      listOf<(AppAuthCore) -> Unit>(
        { core -> core.prefetchConfiguration(prefetch(issuer = issuer, insecure = true), Probe("prefetch")::settle) },
        { core ->
          core.authorize(authorize(issuer = issuer, insecure = true), Probe("insecure authorize")::settle)
          core.cancel {}
        },
      )
    for (first in insecureFirst) {
      val platform = FakePlatform()
      val core = AppAuthCore(platform, RecoveryStash { it.token })
      first(core)
      val launchesBefore = platform.launches.size
      val secure = Probe("secure authorize")
      core.authorize(authorize(issuer = issuer, insecure = false), secure::settle)
      assertEquals("error:service_configuration_fetch_error", secure.outcome)
      assertEquals(launchesBefore, platform.launches.size)
      assertEquals(listOf(true, false), platform.fetches.map { it.connection.allowInsecureHttp })
    }
  }

  @Test
  fun aSecureCallsDocumentIsServedToLaterSecureCalls() {
    core.prefetchConfiguration(prefetch(), Probe("prefetch")::settle)
    core.authorize(authorize(), Probe("authorize")::settle)
    assertEquals(1, platform.fetches.size)
    assertEquals("discovered:https://issuer.example", platform.launches.single().configuration.native)
    // An insecure call does not share it: it fetches its own.
    core.refresh(refresh(insecure = true), Probe("insecure refresh")::settle)
    assertEquals(listOf(false, true), platform.fetches.map { it.connection.allowInsecureHttp })
  }

  @Test
  fun unusableEndpointsRejectWithConfigurationError() {
    val probes = List(3) { Probe("call-$it") }
    val incomplete = ServiceConfigurationRequest(null, "https://explicit.example/token", null, null)
    core.refresh(refresh(serviceConfiguration = incomplete), probes[0]::settle)
    core.register(register(serviceConfiguration = incomplete), probes[1]::settle)
    core.authorize(authorize(serviceConfiguration = incomplete), probes[2]::settle)
    assertEquals(listOf("error:configuration_error", "error:configuration_error", "error:configuration_error"), probes.map { it.outcome })
    assertTrue(platform.launches.isEmpty())
  }

  @Test
  fun malformedEndpointsRejectWithConfigurationErrorBeforeAnyStep() {
    val good = "https://explicit.example/page"
    val cases =
      listOf(
        ServiceConfigurationRequest("not a url", good, null, null) to "authorizationEndpoint",
        ServiceConfigurationRequest(good, "https://explicit.example/a b", null, null) to "tokenEndpoint",
        ServiceConfigurationRequest(good, good, "explicit.example/register", null) to "registrationEndpoint",
        ServiceConfigurationRequest(good, good, null, "https://") to "endSessionEndpoint",
        ServiceConfigurationRequest(good, "http://[::1", null, null) to "tokenEndpoint",
      )
    for ((endpoints, key) in cases) {
      val outcomes = mutableListOf<String>()
      val collect = { settlement: Settlement ->
        outcomes += (settlement as? Settlement.Rejected)?.failure?.let { "${it.code}: ${it.message}" } ?: "settled: $settlement"
      }
      core.refresh(refresh(serviceConfiguration = endpoints), collect)
      core.register(register(serviceConfiguration = endpoints), collect)
      core.authorize(authorize(serviceConfiguration = endpoints), collect)
      core.logout(logout(serviceConfiguration = endpoints), collect)
      core.prefetchConfiguration(prefetch(serviceConfiguration = endpoints), collect)
      assertEquals(List(5) { "${AppAuthCore.CONFIGURATION_ERROR}: serviceConfiguration.$key is not a URL" }, outcomes)
    }
    assertTrue(platform.explicitConfigurations.isEmpty())
    assertTrue(platform.launches.isEmpty())
  }

  /** Every row of test-fixtures/endpoint-urls.json, as the token endpoint of refresh and as authorize's endpoint. */
  @Test
  fun endpointUrlsFollowTheSharedFixture() {
    val fixture = JsonParser.parseString(
      File(System.getProperty("rnappauth.endpointUrls") ?: error("rnappauth.endpointUrls is not set")).readText(),
    ).asJsonObject
    val good = "https://explicit.example/page"
    for (element in fixture.getAsJsonArray("rows")) {
      val row = element.asJsonObject
      val (id, url, accepted) = Triple(row.get("id").asString, row.get("url").asString, row.get("accepted").asBoolean)
      val outcomes = mutableListOf<String>()
      val collect = { settlement: Settlement ->
        outcomes += (settlement as? Settlement.Rejected)?.failure?.let { "${it.code}: ${it.message}" } ?: "settled"
      }
      val (refreshes, launches) = platform.refreshes.size to platform.launches.size
      core.refresh(refresh(serviceConfiguration = ServiceConfigurationRequest(good, url, null, null)), collect)
      core.authorize(authorize(serviceConfiguration = ServiceConfigurationRequest(url, good, null, null), insecure = true), collect)
      if (accepted) {
        assertEquals(id, emptyList<String>(), outcomes)
        assertEquals(id, refreshes + 1, platform.refreshes.size)
        assertEquals(id, launches + 1, platform.launches.size)
        platform.refreshes.last().done(Settlement.Success("refreshed"))
        core.cancel(Probe("cancel")::settle)
      } else {
        assertEquals(
          id,
          listOf("tokenEndpoint", "authorizationEndpoint").map { "${AppAuthCore.CONFIGURATION_ERROR}: serviceConfiguration.$it is not a URL" },
          outcomes,
        )
        assertEquals(id, refreshes, platform.refreshes.size)
        assertEquals(id, launches, platform.launches.size)
      }
    }
  }

  @Test
  fun browserEndpointsMustUseHttpsUnlessInsecureHttpIsAllowed() {
    // (endpoint, insecure, launches)
    val cases =
      listOf(
        Triple("https://idp.example/page", false, true),
        Triple("HTTPS://idp.example/page", false, true),
        Triple("http://idp.example/page", false, false),
        Triple("http://127.0.0.1:9010/page", false, false),
        Triple("http://idp.example/page", true, true),
        Triple("ftp://idp.example/page", true, false),
        Triple("idp.example/page", true, false),
      )
    for ((endpoint, insecure, launches) in cases) {
      for ((kind, discovered) in listOf(FlowKind.Authorize to false, FlowKind.Authorize to true, FlowKind.Logout to false, FlowKind.Logout to true)) {
        val platform = FakePlatform()
        val core = AppAuthCore(platform, RecoveryStash<Delivery> { it.token })
        val label = "$kind ${if (discovered) "discovered" else "configured"} $endpoint insecure=$insecure"
        var failure: Failure? = null
        val settle = { settlement: Settlement -> failure = (settlement as? Settlement.Rejected)?.failure }
        if (kind == FlowKind.Authorize) {
          if (discovered) {
            platform.discoveredAuthorizationEndpoint = { endpoint }
            core.authorize(authorize(insecure = insecure), settle)
          } else {
            core.authorize(authorize(serviceConfiguration = ServiceConfigurationRequest(endpoint, "https://t", null, null), insecure = insecure), settle)
          }
        } else {
          if (discovered) {
            platform.discoveredEndSessionEndpoint = endpoint
            core.logout(logout(insecure = insecure), settle)
          } else {
            core.logout(logout(ServiceConfigurationRequest("https://a", "https://t", null, endpoint), insecure), settle)
          }
        }
        assertEquals(label, if (launches) 1 else 0, platform.launches.size)
        if (!launches) {
          assertEquals(label, AppAuthCore.CONFIGURATION_ERROR, failure?.code)
          // A configured endpoint without a scheme fails the URL check first.
          val expected = if (!discovered && "://" !in endpoint) "is not a URL" else "must use https"
          assertTrue(label, failure?.message?.contains(expected) == true)
        }
      }
    }
  }

  @Test
  fun discoveryFailuresRejectTheCall() {
    platform.discoveryFailure = Failure("service_configuration_fetch_error", "Network error")
    val authorize = Probe("authorize")
    core.authorize(authorize(), authorize::settle)
    assertEquals("error:service_configuration_fetch_error", authorize.outcome)
    assertEquals(FlowState.Settled, core.flowState)
    // The failed authorize does not block the next one (I3 only holds while a flow is live).
    platform.discoveryFailure = null
    core.authorize(authorize(), Probe("next")::settle)
    assertEquals(1, platform.launches.size)
  }

  // ---- Prefetch (#1140) ----

  @Test
  fun prefetchNeverBlocksItsCaller() {
    // #1140: 9.x waited on a latch for discovery, on the native modules thread, and never woke up
    // when discovery failed. The call must return before discovery answers.
    platform.holdDiscovery = true
    val probe = Probe("prefetch")
    val returned = CountDownLatch(1)
    val caller = Thread {
      core.prefetchConfiguration(prefetch(), probe::settle)
      returned.countDown()
    }
    caller.start()
    assertTrue("prefetchConfiguration blocked its caller", returned.await(2, TimeUnit.SECONDS))
    assertEquals("pending", probe.outcome)

    platform.discoveryFailure = Failure("service_configuration_fetch_error", "Connection refused")
    platform.answer(platform.fetches.single())
    assertEquals("error:service_configuration_fetch_error", probe.outcome)
  }

  @Test
  fun prefetchResolvesTrueWhenDiscoveryIsCached() {
    val first = Probe("first")
    core.prefetchConfiguration(prefetch(), first::settle)
    val second = Probe("second")
    platform.holdDiscovery = true
    core.prefetchConfiguration(prefetch(), second::settle)
    assertEquals(true, first.value)
    assertEquals(true, second.value)
    assertEquals(1, platform.fetches.size)
  }

  @Test
  fun prefetchKeepsNoExplicitEndpointsForTheIssuer() {
    // Explicit endpoints skip the `iss` check, so an issuer-only call must discover, as on iOS.
    core.prefetchConfiguration(prefetch(serviceConfiguration = endpoints()), Probe("prefetch")::settle)
    core.refresh(refresh(), Probe("refresh")::settle)
    assertEquals(listOf("https://issuer.example"), platform.fetches.map { it.issuer })
    assertEquals("discovered:https://issuer.example", platform.refreshes.single().configuration.native)
  }

  @Test
  fun prefetchWarmsUpTheAuthorizationEndpointAndInvalidateReleases() {
    core.prefetchConfiguration(prefetch(warm = true), Probe("warm")::settle)
    core.prefetchConfiguration(prefetch(warm = false), Probe("cold")::settle)
    assertEquals(listOf<String?>("https://issuer.example/authorize"), platform.warmUps)
    core.invalidate()
    assertEquals(1, platform.releases)
  }

  @Test
  fun aDiscoveryThatAnswersAfterInvalidateStartsNoWarmUp() {
    platform.holdDiscovery = true
    val probe = Probe("warm")
    core.prefetchConfiguration(prefetch(warm = true), probe::settle)
    core.invalidate()
    platform.answer(platform.fetches.single())
    assertTrue(platform.warmUps.isEmpty())
    assertEquals(1, platform.releases)
    assertEquals(true, probe.value)
  }

  @Test
  fun prefetchPreloadsNoAuthorizationEndpointThatAuthorizeWouldReject() {
    val http = ServiceConfigurationRequest("http://explicit.example/authorize", "http://explicit.example/token", null, null)
    val secure = Probe("secure")
    core.prefetchConfiguration(prefetch(serviceConfiguration = http, warm = true), secure::settle)
    val insecure = Probe("insecure")
    core.prefetchConfiguration(prefetch(serviceConfiguration = http, warm = true, insecure = true), insecure::settle)
    assertEquals(listOf(null, "http://explicit.example/authorize"), platform.warmUps)
    assertEquals(true, secure.value)
    assertEquals(true, insecure.value)
  }

  @Test
  fun prefetchWarmsUpTheBrowserTheAllowListSelects() {
    core.prefetchConfiguration(prefetch(warm = true, browsers = listOf("chromeCustomTab")), Probe("chrome")::settle)
    core.prefetchConfiguration(prefetch(warm = true), Probe("any")::settle)
    assertEquals(listOf(listOf("chromeCustomTab"), null), platform.warmUpBrowsers)
  }

  @Test
  fun prefetchResolvesTrueWhenTheAllowListMatchesNothing() {
    val probe = Probe("firefox")
    core.prefetchConfiguration(prefetch(warm = true, browsers = listOf("firefox")), probe::settle)
    assertEquals(true, probe.value)
    assertEquals(listOf(listOf("firefox")), platform.warmUpBrowsers)
  }

  // ---- cancel() (I8) ----

  @Test
  fun cancelDuringDiscoverySettlesAndNeverOpensTheBrowser() {
    platform.holdDiscovery = true
    val authorize = Probe("authorize")
    core.authorize(authorize(), authorize::settle)
    assertTrue(cancel())
    assertEquals("error:flow_cancelled", authorize.outcome)
    platform.answer(platform.fetches.single())
    assertTrue(platform.launches.isEmpty())
  }

  @Test
  fun cancelBeforeTheActivityStartsSkipsTheLaunch() {
    val authorize = Probe("authorize")
    core.authorize(authorize(), authorize::settle)
    assertTrue(cancel())
    platform.present()
    assertEquals("error:flow_cancelled", authorize.outcome)
    assertEquals(1, authorize.settlements)
    assertEquals(FlowState.Settled, core.flowState)
  }

  @Test
  fun cancelWhileWaitingThenTheLateRedirectIsIgnored() {
    val authorize = Probe("authorize")
    core.authorize(authorize(), authorize::settle)
    platform.present()
    assertTrue(cancel())
    core.onBrowserResult(redirect())
    assertEquals("error:flow_cancelled", authorize.outcome)
    assertEquals(1, authorize.settlements)
    assertTrue(platform.exchanges.isEmpty())
    assertFalse(stash.hasPending)
    assertFalse(cancel())
  }

  @Test
  fun cancelDuringTheExchangeIsANoOp() {
    val authorize = Probe("authorize")
    core.authorize(authorize(), authorize::settle)
    platform.present()
    core.onBrowserResult(redirect())
    assertFalse(cancel())
    platform.exchanges.single().done(Settlement.Success(mapOf("accessToken" to "token")))
    assertEquals("result", authorize.outcome)
  }

  // ---- A delivery is addressed to its launch ----

  /** Authorize A, cancel it at consent, then authorize B, whose browser is now showing. */
  private fun cancelledThenRelaunched(): Pair<Probe, Probe> {
    val first = Probe("first")
    core.authorize(authorize(), first::settle)
    platform.present()
    assertTrue(cancel())
    val second = Probe("second")
    core.authorize(authorize(), second::settle)
    platform.present()
    assertEquals(listOf("state-1", "state-2"), platform.launches.map { it.state })
    return first to second
  }

  @Test
  fun aStaleCancelFromTheEarlierLaunchDoesNotSettleTheNewFlow() {
    // A's browser closing late (its activity settling after cancel()) reached B and rejected it
    // user_cancelled.
    val (first, second) = cancelledThenRelaunched()
    val ignored = core.ignoredEvents
    core.onBrowserResult(
      Delivery("intent-stale", "state-1", FlowKind.Authorize, RedirectOutcome.UserCancelled("The browser was closed"), recoverable = false),
    )
    assertEquals("pending", second.outcome)
    assertEquals(FlowState.AwaitingRedirect, core.flowState)
    assertEquals(ignored + 1, core.ignoredEvents)
    core.onBrowserResult(redirect())
    assertEquals(1, platform.exchanges.size)
    assertEquals("error:flow_cancelled", first.outcome)
    assertEquals(1, first.settlements)
  }

  @Test
  fun aRedirectForTheEarlierLaunchIsIgnoredNotRejected() {
    val (_, second) = cancelledThenRelaunched()
    core.onBrowserResult(redirect(state = "state-1", launchState = "state-1"))
    assertEquals("pending", second.outcome)
    assertEquals(FlowState.AwaitingRedirect, core.flowState)
    assertTrue(platform.exchanges.isEmpty())
    assertFalse(stash.hasPending)
  }

  @Test
  fun aWrongStateOnTheFlowsOwnLaunchStillRejects() {
    val (_, second) = cancelledThenRelaunched()
    core.onBrowserResult(redirect(state = "state-1", launchState = "state-2"))
    assertEquals("error:authentication_error", second.outcome)
    assertTrue(platform.exchanges.isEmpty())
  }

  // ---- iss (RFC 9207) ----

  @Test
  fun aRequiredIssuerMustBePresentAndMatch() {
    platform.discoveredPolicy = IssuerPolicy("https://issuer.example", required = true)
    for ((iss, outcome) in listOf(null to "error:authentication_error", "https://attacker.example" to "error:authentication_error", "https://issuer.example" to "pending")) {
      val core = AppAuthCore(platform, RecoveryStash { it.token })
      val probe = Probe("authorize")
      val exchanges = platform.exchanges.size
      core.authorize(authorize(), probe::settle)
      platform.present()
      core.onBrowserResult(redirect(iss = iss))
      assertEquals("iss=$iss", outcome, probe.outcome)
      assertEquals("iss=$iss", if (outcome == "pending") exchanges + 1 else exchanges, platform.exchanges.size)
    }
  }

  @Test
  fun explicitEndpointsCarryNoIssuerToCheck() {
    val probe = Probe("authorize")
    core.authorize(authorize(serviceConfiguration = endpoints()), probe::settle)
    platform.present()
    core.onBrowserResult(redirect(iss = "https://anyone.example"))
    assertEquals(1, platform.exchanges.size)
  }

  // ---- Logout (I1, I3) ----

  @Test
  fun aLateLogoutResultAfterCancelIsIgnoredWithoutAWarning() {
    // The dropped-logout warning blamed a reload for this module's own late result.
    val logout = Probe("logout")
    core.logout(logout(), logout::settle)
    platform.present()
    assertTrue(cancel())
    core.onBrowserResult(endSession())
    assertEquals("error:flow_cancelled", logout.outcome)
    assertEquals(emptyList<String>(), platform.warnings)
  }

  @Test
  fun aDuplicateLogoutResultIsIgnoredWithoutAWarning() {
    val logout = Probe("logout")
    core.logout(logout(), logout::settle)
    platform.present()
    val result = endSession()
    core.onBrowserResult(result)
    core.onBrowserResult(result)
    core.onBrowserResult(endSession())
    assertEquals("result", logout.outcome)
    assertEquals(1, logout.settlements)
    assertEquals(emptyList<String>(), platform.warnings)
  }

  @Test
  fun aLogoutResultForAModuleThatNeverLoggedOutIsDroppedWithAWarning() {
    core.onBrowserResult(endSession(state = "state-earlier-module"))
    assertEquals(listOf(AppAuthCore.DROPPED_LOGOUT_WARNING), platform.warnings)
    assertFalse(stash.hasPending)
  }

  @Test
  fun aSecondLogoutDoesNotTakeTheFirstOnesPromise() {
    // 9.x kept one logout promise field, which a second logout overwrote.
    val first = Probe("first")
    val second = Probe("second")
    core.logout(logout(), first::settle)
    platform.present()
    core.logout(logout(), second::settle)
    core.onBrowserResult(endSession())
    assertEquals("error:authentication_in_progress", second.outcome)
    assertEquals("result", first.outcome)
    assertEquals(1, first.settlements)
  }

  @Test
  fun logoutHasNoHeadersAndTheDefaultTimeout() {
    platform.holdDiscovery = true
    core.logout(logout(), Probe("logout")::settle)
    val fetch = platform.fetches.single()
    assertEquals(ConnectionOptions(emptyMap(), 15000, allowInsecureHttp = false), fetch.connection)
  }

  @Test
  fun logoutWithoutAnEndSessionEndpointRejectsBeforeAnyLaunch() {
    val explicit = mutableListOf<Settlement>()
    core.logout(logout(serviceConfiguration = endpoints())) { explicit += it }
    platform.discoveredEndSessionEndpoint = null
    val discovered = mutableListOf<Settlement>()
    core.logout(logout()) { discovered += it }

    for (settlements in listOf(explicit, discovered)) {
      val failure = (settlements.single() as Settlement.Rejected).failure
      assertEquals(AppAuthCore.CONFIGURATION_ERROR, failure.code)
      assertEquals("The service configuration has no endSessionEndpoint", failure.message)
    }
    assertTrue(platform.launches.isEmpty())
    assertEquals(FlowState.Settled, core.flowState)
  }

  @Test
  fun logoutLaunchesWithAnExplicitEndSessionEndpoint() {
    val withEndSession = endpoints().copy(endSessionEndpoint = "https://explicit.example/logout")
    core.logout(logout(serviceConfiguration = withEndSession), Probe("logout")::settle)
    assertEquals(1, platform.launches.size)
  }

  @Test
  fun launchFailuresUseEachFlowsCode() {
    val authorize = Probe("authorize")
    core.authorize(authorize(), authorize::settle)
    platform.launches.last().done(LaunchOutcome.Failed(LaunchFailure.StartFailed("No activity")))
    val logout = Probe("logout")
    core.logout(logout(), logout::settle)
    platform.launches.last().done(LaunchOutcome.Failed(LaunchFailure.StartFailed("No activity")))
    val noBrowser = Probe("noBrowser")
    core.logout(logout(), noBrowser::settle)
    platform.launches.last().done(LaunchOutcome.Failed(LaunchFailure.BrowserNotFound("No browser")))
    assertEquals("error:authentication_failed", authorize.outcome)
    assertEquals("error:end_session_failed", logout.outcome)
    assertEquals("error:browser_not_found", noBrowser.outcome)
  }

  @Test
  fun aNewFlowThatDiscardsARecoveredResultWarns() {
    // Behaviour change 14 depends on call order: recovery must run before the next authorize.
    stash.offer(redirect())
    core.authorize(authorize(), Probe("authorize")::settle)
    assertEquals(listOf(AppAuthCore.DISCARDED_ORPHAN_WARNING), platform.warnings)
    platform.launches.last().done(LaunchOutcome.Failed(LaunchFailure.StartFailed("No activity")))
    assertEquals("null", Probe("resume").also { core.resumePendingAuthorize(resume(), it::settle) }.outcome)

    stash.offer(redirect())
    core.logout(logout(), Probe("logout")::settle)
    assertEquals(2, platform.warnings.size)
  }

  @Test
  fun aNewFlowWithNothingToDiscardDoesNotWarn() {
    core.authorize(authorize(), Probe("first")::settle)
    platform.present()
    // The host patch offers the live flow's own result, then the listener takes it: not an orphan.
    val own = redirect()
    stash.offer(own)
    core.onBrowserResult(own)
    platform.exchanges.single().done(Settlement.Success(mapOf("accessToken" to "token")))
    core.authorize(authorize(), Probe("second")::settle)
    assertEquals(emptyList<String>(), platform.warnings)
  }

  @Test
  fun cancelResolvesFalseWithNothingInFlight() {
    assertFalse(cancel())
    assertEquals(FlowState.Idle, core.flowState)
  }

  @Test
  fun resumeWithNothingResolvesNull() {
    val probe = Probe("resume")
    core.resumePendingAuthorize(resume(), probe::settle)
    assertEquals("null", probe.outcome)
    assertNull(probe.value)
  }

  // ---- the browser step ----

  @Test
  fun aRedirectMustCarryTheStateTheLiveFlowSent() {
    // I4 against the in-flight request: a redirect parsed against another request (a stale browser
    // activity, or an injected redirect) matches that request, not this flow.
    val probe = Probe("authorize")
    core.authorize(authorize(), probe::settle)
    platform.present()
    core.onBrowserResult(redirect(state = "state-of-an-earlier-flow"))
    assertEquals("error:authentication_error", probe.outcome)
    assertTrue(platform.exchanges.isEmpty())
  }

  @Test
  fun theLaunchRecordsTheStateOfTheRequestItBuilt() {
    val probe = Probe("authorize")
    core.authorize(authorize(), probe::settle)
    val launch = platform.launches.single()
    assertTrue(launch.shouldLaunch("state-built"))
    launch.done(LaunchOutcome.Started)
    assertEquals(FlowState.Launching, core.flowState)
    assertTrue(core.shouldOpenBrowser("state-built"))
    assertFalse(core.shouldOpenBrowser("state-other"))
    core.onBrowserPresented("state-other")
    assertEquals(FlowState.Launching, core.flowState)
    core.onBrowserPresented("state-built")
    assertEquals(FlowState.AwaitingRedirect, core.flowState)
    core.onBrowserResult(redirect(state = "state-built", launchState = "state-built"))
    assertEquals(1, platform.exchanges.size)
  }

  @Test
  fun aBrowserThatCannotOpenSettlesItsFlow() {
    val probe = Probe("authorize")
    core.authorize(authorize(), probe::settle)
    val launch = platform.launches.single()
    launch.shouldLaunch(launch.state)
    launch.done(LaunchOutcome.Started)
    core.onBrowserLaunchFailed("state-other", LaunchFailure.BrowserNotFound("No browser"))
    assertEquals("pending", probe.outcome)
    core.onBrowserLaunchFailed(launch.state, LaunchFailure.BrowserNotFound("No browser"))
    assertEquals("error:browser_not_found", probe.outcome)
  }

  @Test
  fun aRejectedLaunchSettlesWithItsOwnCode() {
    // The redirect receiver check rejects before any browser opens.
    val probe = Probe("authorize")
    core.authorize(authorize(), probe::settle)
    platform.launches.single().done(LaunchOutcome.Failed(LaunchFailure.Rejected(Failure("configuration_error", "Declare the receiver"))))
    assertEquals("error:configuration_error", probe.outcome)
  }

  @Test
  fun cancelSettlesFirstThenClosesTheBrowser() {
    val probe = Probe("authorize")
    core.authorize(authorize(), probe::settle)
    platform.present()
    var closedWhenSettled: Int? = null
    core.cancel { closedWhenSettled = platform.browsersClosed }
    assertEquals("error:flow_cancelled", probe.outcome)
    assertEquals(1, platform.browsersClosed)
    assertEquals(1, closedWhenSettled)
    assertFalse(cancel())
    assertEquals(1, platform.browsersClosed)
  }

  @Test
  fun cancelClosesOnlyTheBrowserStepOfTheCancelledLaunch() {
    // The close names the launch, so it cannot reach a newer flow's browser step.
    val (_, second) = cancelledThenRelaunched()
    assertEquals(listOf(platform.launches.first().state), platform.closedBrowsers)
    assertTrue(cancel())
    assertEquals(platform.launches.map { it.state }, platform.closedBrowsers)
    assertEquals("error:flow_cancelled", second.outcome)
  }

  @Test
  fun aFlowCancelledBeforeItBuiltItsLaunchClosesNothing() {
    core.authorize(authorize(), Probe("authorize")::settle)
    assertTrue(cancel())
    assertEquals(emptyList<String>(), platform.closedBrowsers)
  }

  @Test
  fun aFlowCancelledBeforeItsBrowserOpenedNoLongerWantsIt() {
    val probe = Probe("authorize")
    core.authorize(authorize(), probe::settle)
    val launch = platform.launches.single()
    launch.shouldLaunch(launch.state)
    launch.done(LaunchOutcome.Started)
    assertTrue(cancel())
    assertFalse(core.shouldOpenBrowser(launch.state))
    assertFalse(launch.shouldLaunch(launch.state))
  }

  @Test
  fun aLogoutResultNoFlowTakesIsDroppedWithAWarning() {
    core.onBrowserResult(endSession())
    assertEquals(listOf(AppAuthCore.DROPPED_LOGOUT_WARNING), platform.warnings)
    assertEquals("null", Probe("resume").also { core.resumePendingAuthorize(resume(), it::settle) }.outcome)
  }

  @Test
  fun aLiveLogoutResultIsNotWarnedAbout() {
    val probe = Probe("logout")
    core.logout(logout(), probe::settle)
    platform.present()
    core.onBrowserResult(endSession())
    assertEquals("result", probe.outcome)
    assertTrue(platform.warnings.isEmpty())
  }

  // ---- helpers ----

  private fun cancel(): Boolean {
    var cancelled = false
    core.cancel { cancelled = (it as Settlement.Success).value as Boolean }
    return cancelled
  }

  private var intents = 0

  // The `state` of the last launch's request, which is what the live flow expects back.
  private fun launchedState(): String = platform.launches.lastOrNull()?.state ?: "no-launch"

  private fun redirect(iss: String? = null, state: String = launchedState(), launchState: String = launchedState()) =
    Delivery(
      "intent-${++intents}",
      launchState,
      FlowKind.Authorize,
      RedirectOutcome.Redirect(error = null, state = state, stateMatches = true, iss = iss, requestPolicy = null, result = mapOf("authorizationCode" to "code")),
    )

  private fun endSession(state: String = launchedState()) =
    Delivery(
      "intent-${++intents}",
      state,
      FlowKind.Logout,
      RedirectOutcome.Redirect(error = null, state = state, stateMatches = true, iss = null, requestPolicy = null, result = mapOf("state" to state)),
      recoverable = false,
    )

  private fun endpoints() =
    ServiceConfigurationRequest("https://explicit.example/authorize", "https://explicit.example/token", null, null)

  // ---- Revoke: the endpoint, discovery and the cache; no flow slot ----

  @Test
  fun revokeUsesAnExplicitEndpointAsIsWithoutDiscovery() {
    val probe = Probe("revoke")
    core.revoke(revoke(issuer = "https://issuer.example", endpoint = "https://explicit.example/revoke"), probe::settle)
    val posted = platform.revocations.single()
    assertEquals("https://explicit.example/revoke", posted.endpoint)
    assertTrue(platform.fetches.isEmpty())
    // An explicit endpoint needs no authorization and token endpoints.
    assertTrue(platform.explicitConfigurations.isEmpty())
    posted.done(Settlement.Success(null))
    assertEquals("null", probe.outcome)
  }

  @Test
  fun revokeDiscoversTheEndpointWithItsOwnConnection() {
    core.revoke(revoke(timeoutSeconds = 4.0, insecure = true), Probe("revoke")::settle)
    val fetch = platform.fetches.single()
    assertEquals("https://issuer.example", fetch.issuer)
    val posted = platform.revocations.single()
    assertEquals("https://issuer.example/revoke", posted.endpoint)
    // Revoke sends no custom or additional headers.
    for (connection in listOf(fetch.connection, posted.connection)) {
      assertEquals(ConnectionOptions(emptyMap(), 4000, allowInsecureHttp = true), connection)
    }
  }

  @Test
  fun revokeRejectsADiscoveryFailureWithoutPosting() {
    platform.discoveryFailure = Failure("service_configuration_fetch_error", "Network error")
    val probe = Probe("revoke")
    core.revoke(revoke(), probe::settle)
    assertEquals("error:service_configuration_fetch_error", probe.outcome)
    assertTrue(platform.revocations.isEmpty())
  }

  @Test
  fun revokeRejectsAnHttpIssuerWithoutTheFlagWithoutPosting() {
    val probe = Probe("revoke")
    core.revoke(revoke(issuer = "http://issuer.example"), probe::settle)
    assertEquals("error:service_configuration_fetch_error", probe.outcome)
    assertTrue(platform.revocations.isEmpty())
  }

  @Test
  fun revokeRejectsADocumentWithoutARevocationEndpoint() {
    platform.discoveredRevocationEndpoint = { null }
    val failures = mutableListOf<Failure>()
    core.revoke(revoke()) { settlement -> failures += (settlement as Settlement.Rejected).failure }
    assertEquals("service_configuration_fetch_error", failures.single().code)
    assertEquals("The openid config does not specify a revocation endpoint", failures.single().message)
    assertTrue(platform.revocations.isEmpty())
  }

  @Test
  fun aDiscoveryWithHeadersNeitherFillsTheCache() {
    // The header call first: its document is not cached, so the header-free call and revoke after
    // it fetch their own, and revoke then reads the header-free call's document.
    core.refresh(refresh(additionalHeaders = mapOf("X-Tenant" to "a")), Probe("headers")::settle)
    core.refresh(refresh(), Probe("no headers")::settle)
    assertEquals(listOf(mapOf("X-Tenant" to "a"), emptyMap()), platform.fetches.map { it.connection.headers })
    core.revoke(revoke(), Probe("revoke")::settle)
    assertEquals(2, platform.fetches.size)
    assertEquals("https://issuer.example/revoke", platform.revocations.single().endpoint)
  }

  @Test
  fun aDiscoveryWithHeadersNeverReadsTheCache() {
    // The header-free call first fills the cache; each call that sends a header discovers again,
    // with its own headers, whichever option carries them.
    core.refresh(refresh(), Probe("no headers")::settle)
    core.refresh(refresh(additionalHeaders = mapOf("X-Tenant" to "b")), Probe("additionalHeaders")::settle)
    val authorizeHeaders = CustomHeaders(mapOf("X-Authorize" to "c"), null, null)
    core.prefetchConfiguration(
      prefetch().copy(customHeaders = authorizeHeaders),
      Probe("customHeaders.authorize")::settle,
    )
    assertEquals(
      listOf(emptyMap(), mapOf("X-Tenant" to "b"), mapOf("X-Authorize" to "c")),
      platform.fetches.map { it.connection.headers },
    )
    // The cached document is still the header-free call's.
    core.refresh(refresh(), Probe("no headers again")::settle)
    assertEquals(3, platform.fetches.size)
  }

  @Test
  fun revokeDiscoversItselfWhenOnlyAHeaderCallDiscovered() {
    core.prefetchConfiguration(prefetch().copy(additionalHeaders = mapOf("X-Tenant" to "a")), Probe("prefetch")::settle)
    core.revoke(revoke(), Probe("revoke")::settle)
    assertEquals(listOf(mapOf("X-Tenant" to "a"), emptyMap()), platform.fetches.map { it.connection.headers })
    assertEquals("https://issuer.example/revoke", platform.revocations.single().endpoint)
  }

  @Test
  fun revokeUsesTheDocumentPrefetchCached() {
    core.prefetchConfiguration(prefetch(), Probe("prefetch")::settle)
    core.revoke(revoke(), Probe("revoke")::settle)
    assertEquals(1, platform.fetches.size)
    assertEquals("https://issuer.example/revoke", platform.revocations.single().endpoint)
  }

  @Test
  fun revokePassesTheRejectionThrough() {
    val failures = mutableListOf<Failure>()
    core.revoke(revoke(endpoint = "https://explicit.example/revoke")) { settlement -> failures += (settlement as Settlement.Rejected).failure }
    platform.revocations.single().done(Settlement.Rejected(Failure("revoke_failed", "Token revocation failed with HTTP status 307")))
    assertEquals("Token revocation failed with HTTP status 307", failures.single().message)
  }

  @Test
  fun revokeDoesNotTakeTheFlowSlot() {
    val authorize = Probe("authorize")
    core.authorize(authorize(), authorize::settle)
    platform.present()
    assertEquals(FlowState.AwaitingRedirect, core.flowState)
    val during = Probe("revoke during authorize")
    core.revoke(revoke(), during::settle)
    platform.revocations.single().done(Settlement.Success(null))
    assertEquals("null", during.outcome)
    assertEquals(FlowState.AwaitingRedirect, core.flowState)
    assertEquals("pending", authorize.outcome)

    // A revoke in flight does not block an interactive flow either.
    val fresh = AppAuthCore(FakePlatform(), RecoveryStash { it.token })
    fresh.revoke(revoke(), Probe("pending revoke")::settle)
    fresh.authorize(authorize(), Probe("authorize after revoke")::settle)
    assertEquals(FlowState.Launching, fresh.flowState)
  }

  private fun revoke(
    issuer: String? = "https://issuer.example",
    endpoint: String? = null,
    timeoutSeconds: Double = 15.0,
    insecure: Boolean = false,
  ) = RevokeRequest(
    issuer = issuer,
    revocationEndpoint = endpoint,
    clientId = "client",
    clientSecret = null,
    tokenToRevoke = "token",
    sendClientId = false,
    includeBasicAuth = false,
    connectionTimeoutMillis = timeoutSeconds * 1000,
    dangerouslyAllowInsecureHttpRequests = insecure,
  )

  private fun authorize(
    issuer: String = "https://issuer.example",
    serviceConfiguration: ServiceConfigurationRequest? = null,
    customHeaders: CustomHeaders? = null,
    additionalHeaders: Map<String, String>? = null,
    timeoutSeconds: Double = 15.0,
    insecure: Boolean = false,
    clientSecret: String? = null,
    clientAuthMethod: String = "basic",
    additionalParameters: Map<String, String>? = null,
  ) = AuthorizeRequest(
    issuer = issuer,
    serviceConfiguration = serviceConfiguration,
    customHeaders = customHeaders,
    additionalHeaders = additionalHeaders,
    connectionTimeoutMillis = timeoutSeconds * 1000,
    dangerouslyAllowInsecureHttpRequests = insecure,
    clientId = "client",
    clientSecret = clientSecret,
    redirectUrl = "com.example:/callback",
    scopes = listOf("openid"),
    additionalParameters = additionalParameters,
    useNonce = true,
    usePKCE = true,
    clientAuthMethod = clientAuthMethod,
    skipCodeExchange = false,
    androidAllowCustomBrowsers = null,
    androidTrustedWebActivity = false,
    androidPrefersEphemeralSession = false,
    androidUseAuthTab = false,
  )

  private fun refresh(
    issuer: String = "https://issuer.example",
    serviceConfiguration: ServiceConfigurationRequest? = null,
    customHeaders: CustomHeaders? = null,
    timeoutSeconds: Double = 15.0,
    insecure: Boolean = false,
    clientSecret: String? = null,
    clientAuthMethod: String = "basic",
    additionalHeaders: Map<String, String>? = null,
  ) = RefreshRequest(
    issuer = issuer,
    serviceConfiguration = serviceConfiguration,
    customHeaders = customHeaders,
    additionalHeaders = additionalHeaders,
    connectionTimeoutMillis = timeoutSeconds * 1000,
    dangerouslyAllowInsecureHttpRequests = insecure,
    clientId = "client",
    clientSecret = clientSecret,
    redirectUrl = "com.example:/callback",
    refreshToken = "refresh-token",
    scopes = null,
    additionalParameters = null,
    clientAuthMethod = clientAuthMethod,
    androidAllowCustomBrowsers = null,
  )

  private fun register(
    serviceConfiguration: ServiceConfigurationRequest? = null,
    customHeaders: CustomHeaders? = null,
  ) = RegisterRequest(
    issuer = "https://issuer.example",
    serviceConfiguration = serviceConfiguration,
    customHeaders = customHeaders,
    additionalHeaders = null,
    connectionTimeoutMillis = 15000.0,
    dangerouslyAllowInsecureHttpRequests = false,
    redirectUrls = listOf("com.example:/callback"),
    responseTypes = null,
    grantTypes = null,
    subjectType = null,
    tokenEndpointAuthMethod = null,
    additionalParameters = null,
  )

  private fun prefetch(
    serviceConfiguration: ServiceConfigurationRequest? = null,
    warm: Boolean = false,
    browsers: List<String>? = null,
    issuer: String = "https://issuer.example",
    insecure: Boolean = false,
  ) =
    PrefetchConfigurationRequest(
      issuer = issuer,
      serviceConfiguration = serviceConfiguration,
      customHeaders = null,
      additionalHeaders = null,
      connectionTimeoutMillis = 15000.0,
      dangerouslyAllowInsecureHttpRequests = insecure,
      warmAndPrefetchChrome = warm,
      androidAllowCustomBrowsers = browsers,
    )

  private fun resume() =
    ResumePendingAuthorizeRequest(null, null, 15000.0, false, null, null, "basic", false)

  private fun logout(serviceConfiguration: ServiceConfigurationRequest? = null, insecure: Boolean = false) =
    LogoutRequest(
      issuer = "https://issuer.example",
      serviceConfiguration = serviceConfiguration,
      idToken = "id-token",
      postLogoutRedirectUrl = "com.example:/logout",
      additionalParameters = null,
      dangerouslyAllowInsecureHttpRequests = insecure,
      androidAllowCustomBrowsers = null,
      androidPrefersEphemeralSession = false,
      androidUseAuthTab = false,
    )
}
