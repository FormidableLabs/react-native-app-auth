package com.rnappauth.recovery

import com.rnappauth.browser.AwaitedRedirect
import com.rnappauth.browser.BrowserPath
import com.rnappauth.browser.BrowserResultSink
import com.rnappauth.core.AppAuthCore
import com.rnappauth.core.ExchangeOptions
import com.rnappauth.core.FakePlatform
import com.rnappauth.flow.Delivery
import com.rnappauth.flow.Failure
import com.rnappauth.flow.FlowKind
import com.rnappauth.flow.LaunchFailure
import com.rnappauth.flow.Probe
import com.rnappauth.flow.RedirectOutcome
import com.rnappauth.flow.Settlement
import com.rnappauth.protocol.ConnectionOptions
import com.rnappauth.requests.AuthorizeRequest
import com.rnappauth.requests.CustomHeaders
import com.rnappauth.requests.LogoutRequest
import com.rnappauth.requests.ResumePendingAuthorizeRequest
import com.rnappauth.results.AuthorizationFields
import com.rnappauth.results.ResultMaps
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * The 17 process-death recovery behaviours that the 9.x instrumentation checked against the Java
 * module, here against the core and the stash, with results arriving the way RNAppAuthActivity
 * sends them: through a [BrowserResultSink], which offers to the stash before the live module's
 * listener runs. Numbers follow the 9.x check order. The real activity, redirect parsing, the sink
 * of the process and the HTTP side of 2, 4, 6, 9 and 14–17 also run on a device in the demo's
 * RNAppAuthRecoveryInstrumentation.
 */
class RecoveryTest {
  private val platform = FakePlatform()
  private val stash = RecoveryStash<Delivery> { it.token }
  private val warnings = mutableListOf<String>()
  private val sink = BrowserResultSink(stash) { warnings += it }

  /** A module: its core listens on the sink, as RNAppAuthModule does from creation to invalidate(). */
  private fun core() = AppAuthCore(platform, stash).also { sink.listen(listener(it)) }

  private val listeners = java.util.IdentityHashMap<AppAuthCore, BrowserResultSink.Listener>()

  private fun listener(core: AppAuthCore): BrowserResultSink.Listener =
    listeners.getOrPut(core) {
      object : BrowserResultSink.Listener {
        override fun shouldOpen(state: String) = core.shouldOpenBrowser(state)

        override fun awaitedRedirect() = core.awaitedRedirect()

        override fun presented(state: String, path: BrowserPath) = core.onBrowserPresented(state)

        override fun presentFailed(state: String, failure: LaunchFailure) = core.onBrowserLaunchFailed(state, failure)

        override fun accept(delivery: Delivery) = core.acceptBrowserResult(delivery)
      }
    }

  /** invalidate(): a JS reload or the module going away. */
  private fun invalidate(core: AppAuthCore) = sink.stopListening(listener(core))

  private var intents = 0

  /**
   * An authorization redirect as RNAppAuthActivity parses it, with the skip-exchange map it maps to.
   * Its `state` is the one the last launch sent, which is what a live flow expects.
   */
  private fun response(pkce: Boolean = true, state: String = platform.launches.lastOrNull()?.state ?: "state"): Delivery {
    val fields = AuthorizationFields("fixture-code", state, "profile", null, null, null, null, emptyMap(), if (pkce) VERIFIER else null, null)
    return Delivery(
      Any(),
      state,
      FlowKind.Authorize,
      RedirectOutcome.Redirect(null, state, stateMatches = true, iss = null, requestPolicy = null, result = ResultMaps.authorizeCode(fields)),
    ).also { intents++ }
  }

  // RNAppAuthActivity never keeps a cancel for recovery.
  private fun cancelled() =
    Delivery(
      Any(),
      platform.launches.lastOrNull()?.state,
      FlowKind.Authorize,
      RedirectOutcome.UserCancelled("The browser was closed"),
      recoverable = false,
    )

  private fun endSession(state: String = platform.launches.lastOrNull()?.state ?: "state") =
    Delivery(
      Any(),
      state,
      FlowKind.Logout,
      RedirectOutcome.Redirect(null, state, stateMatches = true, iss = null, requestPolicy = null, result = mapOf("state" to state)),
      recoverable = false,
    )

  /** What RNAppAuthActivity does when it settles. */
  private fun deliver(delivery: Delivery) = sink.deliver(delivery)

  private fun resume(
    core: AppAuthCore,
    skip: Boolean = true,
    secret: String? = null,
    method: String = "basic",
    parameters: Map<String, String>? = null,
    tokenHeaders: Map<String, String>? = null,
  ): Probe {
    val probe = Probe("resume")
    core.resumePendingAuthorize(
      ResumePendingAuthorizeRequest(CustomHeaders(null, tokenHeaders, null), null, 5000.0, true, parameters, secret, method, skip),
      probe::settle,
    )
    return probe
  }

  /** A live authorize flow waiting for its redirect. */
  private fun live(core: AppAuthCore, skip: Boolean = true): Probe {
    val probe = Probe("live")
    core.authorize(authorize(skip), probe::settle)
    platform.present()
    return probe
  }

  @Test
  fun check01EmptyStartup() {
    assertEquals("null", resume(core()).outcome)
  }

  @Test
  fun check02SkipExchangePreservesPkce() {
    stash.offer(response())
    val result = resume(core()).value as Map<*, *>
    assertEquals("fixture-code", result["authorizationCode"])
    assertEquals(VERIFIER, result["codeVerifier"])
  }

  @Test
  fun check03ClaimOnlyOnce() {
    stash.offer(response())
    val core = core()
    assertEquals("result", resume(core).outcome)
    assertEquals("null", resume(core).outcome)
    assertEquals("null", resume(core()).outcome)
  }

  @Test
  fun check04SkipExchangeWithoutPkce() {
    stash.offer(response(pkce = false))
    assertFalse("codeVerifier" in (resume(core()).value as Map<*, *>))
  }

  @Test
  fun check05CancellationRejectsOnce() {
    // 9.x stashed a cancel for recovery; a cancel now settles the live flow once and is never kept.
    val core = core()
    val owner = live(core)
    deliver(cancelled())
    assertEquals("error:user_cancelled", owner.outcome)
    assertEquals(1, owner.settlements)
    deliver(cancelled())
    assertFalse(stash.hasPending)
    assertEquals("null", resume(core).outcome)
  }

  @Test
  fun check06ListenerStashesAnOrphanedResponse() {
    val orphaned = core()
    deliver(response())
    assertEquals("result", resume(orphaned).outcome)
  }

  @Test
  fun check07RecoveryCannotStealALiveAuthorization() {
    val core = core()
    live(core)
    stash.offer(response())
    assertEquals("null", resume(core).outcome)
  }

  @Test
  fun check08LiveResultSettlesOnceAndClearsTheStash() {
    val core = core()
    val owner = live(core)
    deliver(response())
    assertEquals("result", owner.outcome)
    assertEquals(1, owner.settlements)
    assertFalse(stash.hasPending)
    assertEquals("null", resume(core).outcome)
  }

  @Test
  fun check09DelayedActivityCallbackCannotRestashARecoveredResult() {
    val core = core()
    val early = response()
    stash.offer(early)
    assertEquals("result", resume(core).outcome)
    deliver(early)
    assertEquals("null", resume(core).outcome)
  }

  @Test
  fun check10RepeatedHostForwardingCannotReplayALiveResult() {
    val core = core()
    val owner = live(core)
    val repeated = response()
    deliver(repeated)
    deliver(repeated)
    assertEquals(1, owner.settlements)
    assertEquals("null", resume(core).outcome)
  }

  @Test
  fun check11RepeatedOldDeliveryCannotSettleANewLogin() {
    val core = core()
    live(core)
    val old = response()
    deliver(old)
    val next = live(core)
    deliver(old)
    assertEquals(0, next.settlements)
    deliver(response())
    assertEquals("result", next.outcome)
    assertEquals(1, next.settlements)
    assertEquals("null", resume(core).outcome)
  }

  @Test
  fun check12LiveResultAndConcurrentStartupRecoveryHaveOneOwner() {
    repeat(RACES) { iteration ->
      val core = core()
      val owner = live(core)
      val racing = response()
      val recovery = AtomicReference<Probe>()
      race({ deliver(racing) }, { recovery.set(resume(core)) })
      val settled = listOf(owner, recovery.get()).count { it.outcome == "result" }
      assertEquals("iteration $iteration", 1, owner.settlements)
      assertEquals("iteration $iteration", 1, recovery.get().settlements)
      assertEquals("iteration $iteration: exactly one owner", 1, settled)
      assertEquals("iteration $iteration: the live flow keeps its result", "result", owner.outcome)
      assertEquals("iteration $iteration", "null", resume(core).outcome)
    }
  }

  @Test
  fun check13ANewLoginCannotChangeThePreviousResultsExchangeOptions() {
    repeat(RACES) { iteration ->
      val exchanges = platform.exchanges.size
      val core = core()
      val owner = Probe("owner")
      core.authorize(authorize(skip = false, secret = "first-secret", headers = mapOf("X-Login" to "first")), owner::settle)
      platform.present()
      val first = response()
      val next = Probe("next")
      race(
        { deliver(first) },
        { core.authorize(authorize(skip = true, secret = "next-secret", headers = mapOf("X-Login" to "next")), next::settle) },
      )
      assertEquals("iteration $iteration", exchanges + 1, platform.exchanges.size)
      val used = platform.exchanges.last().options
      assertEquals("iteration $iteration", "first-secret", used.clientSecret)
      assertEquals("iteration $iteration", mapOf("X-Login" to "first"), used.connection.headers)
      // The next login either started after the result (and is live) or was rejected as in progress.
      assertTrue("iteration $iteration: ${next.outcome}", next.outcome == "pending" || next.outcome == "error:authentication_in_progress")
    }
  }

  @Test
  fun check14BasicAuthTokenHeadersAndTheOriginalVerifier() {
    // The HTTP side (Basic header, header on the wire, code_verifier in the body) runs on a device.
    stash.offer(response())
    resume(core(), skip = false, secret = "fixture-secret", method = "basic", tokenHeaders = mapOf("X-Fixture" to "custom"))
    val exchange = platform.exchanges.single()
    assertEquals(
      ExchangeOptions(ConnectionOptions(mapOf("X-Fixture" to "custom"), 5000, true), "fixture-secret", "basic", emptyMap()),
      exchange.options,
    )
    assertEquals(VERIFIER, ((exchange.delivery.outcome as RedirectOutcome.Redirect).result as Map<*, *>)["codeVerifier"])
  }

  @Test
  fun check15PostClientAuthentication() {
    stash.offer(response())
    resume(core(), skip = false, secret = "fixture-secret", method = "post")
    assertEquals("post", platform.exchanges.single().options.clientAuthMethod)
  }

  @Test
  fun check16ConcurrentClaimAndAuthorizationOnlyParameters() {
    stash.offer(response())
    val core = core()
    val start = CountDownLatch(1)
    val probes = List(2) { AtomicReference<Probe>() }
    val threads =
      probes.map { probe ->
        Thread {
          start.await()
          probe.set(
            resume(
              core,
              skip = false,
              parameters = mapOf("audience" to "fixture-api", "prompt" to "login", "nonce" to "original-nonce", "state" to "original-state"),
            ),
          )
        }.also(Thread::start)
      }
    start.countDown()
    threads.forEach { it.join(10_000) }
    assertEquals(listOf("null", "pending"), probes.map { it.get().outcome }.sorted())
    assertEquals(mapOf("audience" to "fixture-api"), platform.exchanges.single().options.additionalParameters)
  }

  @Test
  fun check17AFailedExchangeDoesNotReplayAConsumedCode() {
    stash.offer(response())
    val core = core()
    val failed = resume(core, skip = false)
    platform.exchanges.single().done(Settlement.Rejected(Failure("invalid_grant", "Injected failure")))
    assertEquals("error:invalid_grant", failed.outcome)
    assertEquals("null", resume(core, skip = false).outcome)
    assertEquals(1, platform.exchanges.size)
  }

  @Test
  fun aNewStartDiscardsAnOlderOrphan() {
    // Not in 9.x: there, an orphan stayed claimable after a new authorize had started and settled.
    stash.offer(response())
    val core = core()
    val owner = live(core)
    deliver(response())
    assertEquals("result", owner.outcome)
    assertEquals("null", resume(core).outcome)
  }

  @Test
  fun aResultAfterAJsReloadIsClaimedByTheNewModule() {
    // The fixture's processDeath covers a new process; a reload keeps the process and its stash.
    val old = core()
    val lost = live(old)
    invalidate(old)
    deliver(response())
    assertEquals(0, lost.settlements)
    val reloaded = core()
    assertEquals("result", resume(reloaded).outcome)
    assertEquals("null", resume(reloaded).outcome)
  }

  @Test
  fun aResultWithNoModuleWaitsInTheStash() {
    val old = core()
    live(old)
    invalidate(old)
    deliver(response())
    assertTrue(stash.hasPending)
    assertEquals("result", resume(core()).outcome)
  }

  @Test
  fun aLogoutResultWithNoModuleIsDroppedWithAWarning() {
    val old = core()
    old.logout(logout(), Probe("logout")::settle)
    platform.present()
    invalidate(old)
    deliver(endSession())
    assertFalse(stash.hasPending)
    assertEquals(listOf(AppAuthCore.DROPPED_LOGOUT_WARNING), warnings)
    assertEquals("null", resume(core()).outcome)
  }

  @Test
  fun aLogoutResultForANewModuleIsDroppedWithAWarning() {
    val old = core()
    old.logout(logout(), Probe("logout")::settle)
    platform.present()
    invalidate(old)
    val reloaded = core()
    deliver(endSession())
    assertEquals(listOf(AppAuthCore.DROPPED_LOGOUT_WARNING), platform.warnings)
    assertEquals("null", resume(reloaded).outcome)
    // The next logout works.
    val next = Probe("next")
    reloaded.logout(logout(), next::settle)
    platform.present()
    deliver(endSession())
    assertEquals("result", next.outcome)
  }

  @Test
  fun theOldModuleStoppingDoesNotClearTheNewModulesListener() {
    // A reload: the new module listens, then the old one is invalidated. Only the old listener goes.
    val old = core()
    val reloaded = core()
    invalidate(old)
    val probe = live(reloaded)
    deliver(response())
    assertEquals("result", probe.outcome)
    assertFalse(stash.hasPending)
  }

  @Test
  fun theSinkOffersToTheStashBeforeTheLiveModuleSeesTheResult() {
    // If the live module does not take a result (it is going away), the result must already be safe.
    var stashedFirst: Boolean? = null
    sink.listen(
      object : BrowserResultSink.Listener {
        override fun shouldOpen(state: String) = false

        override fun awaitedRedirect(): AwaitedRedirect? = null

        override fun presented(state: String, path: BrowserPath) = Unit

        override fun presentFailed(state: String, failure: LaunchFailure) = Unit

        override fun accept(delivery: Delivery): () -> Unit {
          stashedFirst = stash.hasPending
          return {}
        }
      },
    )
    deliver(response())
    assertEquals(true, stashedFirst)
  }

  @Test
  fun theReceiverForwardsOnlyTheRedirectOfTheLaunchThatOwnsTheBrowserStep() {
    // RNAppAuthRedirectActivity has only the URL, and RNAppAuthActivity parses what it forwards
    // against the launch it holds: a late redirect of an earlier sign-in would settle the next one.
    val core = core()
    val redirect = "io.identityserver.demo:/oauthredirect"
    assertTrue("no flow: forwarded, for recovery", sink.forwardsRedirect(listOf("any"), redirect))
    live(core)
    val first = platform.launches.last().state
    core.cancel {}
    assertTrue("a settled flow owns no browser step", sink.forwardsRedirect(listOf(first), redirect))
    val waiting = live(core)
    val second = platform.launches.last().state
    assertFalse("the earlier launch's redirect", sink.forwardsRedirect(listOf(first), redirect))
    assertFalse("state twice", sink.forwardsRedirect(listOf(second, second), redirect))
    assertFalse("no state, another path", sink.forwardsRedirect(emptyList(), "io.identityserver.demo:/other"))
    assertEquals("pending", waiting.outcome)
    assertTrue("its own redirect", sink.forwardsRedirect(listOf(second), redirect))
    // The flow rejects it, as on the Auth Tab path: a redirect with no state still ends the flow.
    assertTrue("no state, the launch's redirect URL", sink.forwardsRedirect(emptyList(), "$redirect?error=access_denied"))
    invalidate(core)
    assertTrue("JS reloaded: forwarded, for recovery", sink.forwardsRedirect(listOf(first), redirect))
  }

  @Test
  fun theReceiverDropsEveryRedirectWhileTheLaunchOpensItsBrowser() {
    // A Trusted Web Activity launch waits for the browser's session before it opens: its state is
    // not out yet, so no redirect can be its own. RNAppAuthActivity would settle one and finish,
    // and the flow, which takes results only once its browser shows, would wait forever.
    val core = core()
    val redirect = "io.identityserver.demo:/oauthredirect"
    val probe = Probe("live")
    core.authorize(authorize(true), probe::settle)
    val launch = platform.launches.last()
    assertTrue(launch.shouldLaunch(launch.state))
    assertFalse("no state, the launch's redirect URL", sink.forwardsRedirect(emptyList(), redirect))
    assertFalse("the launch's state", sink.forwardsRedirect(listOf(launch.state), redirect))
    platform.present(launch)
    assertTrue("its browser shows: its own redirect", sink.forwardsRedirect(listOf(launch.state), redirect))
    assertTrue("its browser shows: no state", sink.forwardsRedirect(emptyList(), redirect))
    assertEquals("pending", probe.outcome)
  }

  @Test
  fun theReceiverForwardsAStatelessRedirectToTheLogoutRedirectUrl() {
    val core = core()
    val probe = Probe("logout")
    core.logout(logout(), probe::settle)
    platform.present()
    assertTrue(sink.forwardsRedirect(emptyList(), "io.identityserver.demo:/logout"))
    assertFalse(sink.forwardsRedirect(emptyList(), "io.identityserver.demo:/oauthredirect"))
    assertEquals("pending", probe.outcome)
  }

  @Test
  fun recoveryCannotClaimTheRedirectOfACancelledSignIn() {
    // cancel() has settled the flow when its redirect arrives. Recovery that runs while the sink
    // hands the redirect on must not find it in the stash and exchange a code the app cancelled.
    val core = core()
    live(core, skip = false)
    core.cancel {}
    val recovery = AtomicReference<Probe>()
    val module = listener(core)
    sink.listen(
      object : BrowserResultSink.Listener by module {
        override fun accept(delivery: Delivery): () -> Unit {
          val startup = Thread { recovery.set(resume(core, skip = false)) }.also(Thread::start)
          startup.join(WINDOW_MILLIS)
          return module.accept(delivery)
        }
      },
    )
    deliver(response())
    sink.listen(module)
    waitFor { recovery.get() != null }
    assertEquals("null", recovery.get().outcome)
    assertEquals(0, platform.exchanges.size)
    assertFalse(stash.hasPending)
  }

  private fun waitFor(condition: () -> Boolean) {
    val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
    while (!condition()) {
      assertTrue("timed out", System.nanoTime() < deadline)
      Thread.sleep(5)
    }
  }

  @Test
  fun stashClearForgetsPendingAndConsumedResults() {
    val consumed = response()
    stash.offer(consumed)
    assertTrue(stash.claim() === consumed)
    stash.offer(consumed)
    assertFalse(stash.hasPending)
    stash.clear()
    stash.offer(consumed)
    assertTrue(stash.hasPending)
    assertTrue(stash.claim() === consumed)
  }

  private fun race(first: () -> Unit, second: () -> Unit) {
    val ready = CountDownLatch(2)
    val start = CountDownLatch(1)
    val failure = AtomicReference<Throwable>()
    val threads =
      listOf(first, second).map { work ->
        Thread {
          ready.countDown()
          try {
            start.await()
            work()
          } catch (error: Throwable) {
            failure.compareAndSet(null, error)
          }
        }.also(Thread::start)
      }
    assertTrue(ready.await(10, TimeUnit.SECONDS))
    start.countDown()
    threads.forEach { it.join(10_000) }
    failure.get()?.let { throw AssertionError(it) }
  }

  private fun logout() =
    LogoutRequest(
      issuer = "https://fixture.example",
      serviceConfiguration = null,
      idToken = "id-token",
      postLogoutRedirectUrl = "io.identityserver.demo:/logout",
      additionalParameters = null,
      dangerouslyAllowInsecureHttpRequests = true,
      androidAllowCustomBrowsers = null,
      androidPrefersEphemeralSession = false,
      androidUseAuthTab = false,
    )

  private fun authorize(skip: Boolean, secret: String? = null, headers: Map<String, String>? = null) =
    AuthorizeRequest(
      issuer = "https://fixture.example",
      serviceConfiguration = null,
      customHeaders = CustomHeaders(null, headers, null),
      additionalHeaders = null,
      connectionTimeoutMillis = 5000.0,
      dangerouslyAllowInsecureHttpRequests = true,
      clientId = "fixture-client",
      clientSecret = secret,
      redirectUrl = "io.identityserver.demo:/oauthredirect",
      scopes = listOf("profile"),
      additionalParameters = null,
      useNonce = true,
      usePKCE = true,
      clientAuthMethod = "basic",
      skipCodeExchange = skip,
      androidAllowCustomBrowsers = null,
      androidTrustedWebActivity = false,
      androidPrefersEphemeralSession = false,
      androidUseAuthTab = false,
    )

  private companion object {
    const val VERIFIER = "abcdefghijklmnopqrstuvwxyz0123456789ABCDEFG"
    const val RACES = 500
    const val WINDOW_MILLIS = 300L
  }
}
