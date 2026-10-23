package com.rnappauth.recovery

import com.rnappauth.core.AppAuthCore
import com.rnappauth.core.ExchangeOptions
import com.rnappauth.core.FakePlatform
import com.rnappauth.flow.Delivery
import com.rnappauth.flow.Failure
import com.rnappauth.flow.FlowKind
import com.rnappauth.flow.Probe
import com.rnappauth.flow.RedirectOutcome
import com.rnappauth.flow.Settlement
import com.rnappauth.protocol.ConnectionOptions
import com.rnappauth.requests.AuthorizeRequest
import com.rnappauth.requests.CustomHeaders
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
 * module, here against the core and the stash, with the host's MainActivity patch modelled as an
 * offer to the stash before the module's listener runs. Numbers follow the 9.x check order. The
 * real Intent parsing, the listener and the HTTP side of 2, 4, 5, 6, 9 and 14–17 also run on a
 * device in the demo's RNAppAuthRecoveryInstrumentation.
 */
class RecoveryTest {
  private val platform = FakePlatform()
  private val stash = RecoveryStash<Delivery> { it.token }

  private fun core() = AppAuthCore(platform, stash)

  private var intents = 0

  /** A result Intent from AppAuth, already classified, with the skip-exchange map it maps to. */
  private fun response(pkce: Boolean = true): Delivery {
    val fields = AuthorizationFields("fixture-code", "state", "profile", null, null, null, null, emptyMap(), if (pkce) VERIFIER else null)
    return Delivery(
      Any(),
      FlowKind.Authorize,
      RedirectOutcome.Redirect(null, stateMatches = true, iss = null, requestPolicy = null, result = ResultMaps.authorizeCode(fields)),
    ).also { intents++ }
  }

  private fun cancelled() = Delivery(Any(), FlowKind.Authorize, RedirectOutcome.UserCancelled("User cancelled flow"))

  /** What the host's MainActivity patch and React Native do with an activity result, in order. */
  private fun deliver(core: AppAuthCore, delivery: Delivery) {
    stash.offer(delivery)
    core.onBrowserResult(delivery)
  }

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
    stash.offer(cancelled())
    val probe = resume(core())
    assertEquals("error:user_cancelled", probe.outcome)
    assertEquals(1, probe.settlements)
  }

  @Test
  fun check06ListenerStashesAnOrphanedResponse() {
    val orphaned = core()
    orphaned.onBrowserResult(response())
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
    deliver(core, response())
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
    core.onBrowserResult(early)
    stash.offer(early)
    assertEquals("null", resume(core).outcome)
  }

  @Test
  fun check10RepeatedHostForwardingCannotReplayALiveResult() {
    val core = core()
    val owner = live(core)
    val repeated = response()
    deliver(core, repeated)
    deliver(core, repeated)
    assertEquals(1, owner.settlements)
    assertEquals("null", resume(core).outcome)
  }

  @Test
  fun check11RepeatedOldDeliveryCannotSettleANewLogin() {
    val core = core()
    live(core)
    val old = response()
    deliver(core, old)
    val next = live(core)
    deliver(core, old)
    assertEquals(0, next.settlements)
    deliver(core, response())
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
      stash.offer(racing)
      val recovery = AtomicReference<Probe>()
      race({ core.onBrowserResult(racing) }, { recovery.set(resume(core)) })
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
      stash.offer(first)
      val next = Probe("next")
      race(
        { core.onBrowserResult(first) },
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
    deliver(core, response())
    assertEquals("result", owner.outcome)
    assertEquals("null", resume(core).outcome)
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
  }
}
