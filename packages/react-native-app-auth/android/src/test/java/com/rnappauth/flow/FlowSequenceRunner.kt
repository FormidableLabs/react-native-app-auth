package com.rnappauth.flow

import androidx.browser.auth.AuthTabIntent
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.rnappauth.browser.AuthTabResults
import java.io.File
import kotlin.random.Random

/** One event of a sequence: its name and parameters, checked against the fixture's vocabulary. */
internal data class FlowEvent(val name: String, val params: Map<String, String> = emptyMap())

/** test-fixtures/flow-sequences.json, read strictly: unknown events, parameters or expectations fail. */
internal class FlowFixture(val root: JsonObject) {
  val states: List<String> = root.getAsJsonArray("states").map { it.asString }
  val eventNames: Set<String> = root.getAsJsonObject("events").keySet()
  val expectationKeys: Set<String> = root.getAsJsonObject("expect").keySet()
  val sequences: List<JsonObject> = root.getAsJsonArray("sequences").map { it.asJsonObject }
  val randomized: JsonObject = root.getAsJsonObject("randomized")

  fun events(sequence: JsonObject): List<FlowEvent> =
    sequence.getAsJsonArray("events").map { element ->
      val event =
        if (element.isJsonPrimitive) {
          FlowEvent(element.asString)
        } else {
          val entry = element.asJsonObject.entrySet().single()
          FlowEvent(entry.key, entry.value.asJsonObject.entrySet().associate { it.key to it.value.asString })
        }
      require(event.name in eventNames) { "Unknown event ${event.name} in ${sequence.id}" }
      val allowed = PARAMS.getValue(event.name)
      for ((key, value) in event.params) {
        val values = allowed[key] ?: error("Unknown parameter ${event.name}.$key in ${sequence.id}")
        require(values.isEmpty() || value in values) { "Unknown value ${event.name}.$key=$value in ${sequence.id}" }
      }
      event
    }

  /** The platforms a sequence runs on: its `platforms` list, or every platform when it has none. */
  fun platforms(sequence: JsonObject): Set<String> {
    val listed = sequence.getAsJsonArray("platforms") ?: return PLATFORMS
    require(listed.size() > 0) { "Empty platforms in ${sequence.id}" }
    return listed.map { element ->
      element.asString.also { require(it in PLATFORMS) { "Unknown platform $it in ${sequence.id}" } }
    }.toSet()
  }

  fun expectations(sequence: JsonObject): JsonObject {
    val expect = sequence.getAsJsonObject("expect")
    for (key in expect.keySet()) {
      require(key in expectationKeys && key in KNOWN_EXPECTATIONS) { "Unknown expectation $key in ${sequence.id}" }
    }
    return expect
  }

  companion object {
    // Which launch a browser result was produced for; declared before PARAMS, which uses it.
    private val LAUNCHES = setOf("current", "previous")

    // Parameters per event; an empty set means any string (OAuth error codes).
    val PARAMS: Map<String, Map<String, Set<String>>> =
      mapOf(
        "start" to startParams(),
        "startAgain" to startParams(),
        "presented" to emptyMap(),
        "presentFailed" to mapOf("reason" to setOf("browserNotFound", "sessionStartFailed")),
        "redirect" to
          mapOf(
            "state" to setOf("match", "mismatch", "absent"),
            "error" to emptySet(),
            "iss" to setOf("match", "mismatch", "absent"),
            "launch" to LAUNCHES,
          ),
        "userCancel" to mapOf("launch" to LAUNCHES),
        "cancel" to emptyMap(),
        "resultCode" to mapOf("code" to setOf("verificationFailed", "verificationTimedOut", "unknown"), "launch" to LAUNCHES),
        "exchange" to mapOf("result" to setOf("ok", "error"), "code" to emptySet()),
        "processDeath" to emptyMap(),
        "resume" to emptyMap(),
        "concurrentRefresh" to emptyMap(),
        "lateEvent" to emptyMap(),
      )

    val PLATFORMS = setOf("android", "ios")

    val KNOWN_EXPECTATIONS =
      setOf("settled", "earlierSettled", "secondStart", "exchanges", "ignored", "resume", "cancelReturned", "exchangeOptionsUnchanged", "finalState")

    private fun startParams() =
      mapOf(
        "flow" to setOf("authorize", "logout"),
        "skipCodeExchange" to setOf("true", "false"),
        "issRequired" to setOf("true", "false"),
      )

    fun load(): FlowFixture {
      val path = System.getProperty("rnappauth.flowSequences") ?: error("rnappauth.flowSequences is not set")
      return FlowFixture(JsonParser.parseString(File(path).readText()).asJsonObject)
    }
  }
}

internal val JsonObject.id: String get() = get("id").asString

/** What a run produced, in the fixture's terms. */
internal class RunResult(
  val settled: Probe?,
  val earlierSettled: List<Probe>,
  val secondStart: Probe?,
  val exchanges: List<ExchangeRecord>,
  val ignored: Int,
  val resumes: List<Probe>,
  val cancelReturned: List<Boolean>,
  val finalState: FlowState,
)

/**
 * Drives a [FlowHarness] through a sequence, modelling the world around it: the browser session
 * (which outlives the process), the provider's code and request `state` per authorization attempt,
 * and the browser result sink, which offers each recoverable result to the stash before the module
 * sees it.
 */
internal class FlowSequenceRunner(private val harness: FlowHarness, private val invariants: Boolean = false) {
  private var calls = 0
  private var intents = 0
  private var attempt = 0
  private var attemptKind = FlowKind.Authorize
  private var attemptPolicy = IssuerPolicy.NONE
  private val attemptState get() = "state-$attempt"

  // The accepted launch before the current one, for results addressed to it (`launch: previous`).
  private var previousKind: FlowKind? = null
  private var previousPolicy = IssuerPolicy.NONE
  private var lastSkip = false
  private var processDeaths = 0
  private var runnerIgnored = 0

  private var settledProbe: Probe? = null
  private val startProbes = mutableListOf<Probe>()
  private var secondStart: Probe? = null
  private val resumes = mutableListOf<Probe>()
  private val cancelReturned = mutableListOf<Boolean>()

  // Probes created since the last process death; earlier promises died with their process.
  private val liveProbes = mutableListOf<Probe>()

  fun run(events: List<FlowEvent>): RunResult {
    events.forEachIndexed { index, event -> step(event, index) }
    if (invariants) checkEnd()
    return RunResult(
      settledProbe,
      startProbes.dropLast(1),
      secondStart,
      harness.exchanges,
      harness.ignored + runnerIgnored,
      resumes,
      cancelReturned,
      harness.state,
    )
  }

  private fun step(event: FlowEvent, index: Int) {
    val before = harness.state
    val ignoredBefore = harness.ignored + runnerIgnored
    val settlementsBefore = liveProbes.map { it.settlements }
    val exchangesBefore = harness.exchanges.size
    when (event.name) {
      "start" -> settledProbe = start(event, "start@$index").also { startProbes += it }
      "startAgain" -> secondStart = start(event, "startAgain@$index")
      "presented" -> if (!harness.presented(attemptState)) runnerIgnored++
      "presentFailed" -> {
        val failure =
          when (event.params["reason"]) {
            "sessionStartFailed" -> LaunchFailure.StartFailed("The session could not start")
            else -> LaunchFailure.BrowserNotFound("No browser")
          }
        if (!harness.presentFailed(failure)) runnerIgnored++
      }
      "redirect" -> redirect(event.params, launch(event, index))
      "lateEvent" -> redirect(mapOf("state" to "match"), current())
      "userCancel" -> deliver(RedirectOutcome.UserCancelled("User cancelled flow"), launch(event, index))
      "resultCode" -> resultCode(event.params.getValue("code"), launch(event, index))
      "cancel" -> cancelReturned += harness.cancel()
      "exchange" -> {
        check(harness.state == FlowState.Exchanging && harness.hasPendingExchange) {
          "exchange@$index while the coordinator is ${harness.state}"
        }
        val settlement =
          if (event.params["result"] == "error") {
            Settlement.Rejected(Failure(event.params["code"] ?: "invalid_grant", "Exchange failed"))
          } else {
            Settlement.Success("tokens")
          }
        harness.finishExchange(settlement)
      }
      "processDeath" -> {
        processDeaths++
        harness.processDeath()
        liveProbes.clear()
        startProbes.clear()
        settledProbe = null
      }
      "resume" -> {
        val probe = Probe("resume@$index").also { liveProbes += it; resumes += it }
        harness.resume(lastSkip, CallOptions.forCall(++calls), probe)
        if (invariants && before.isLive()) {
          // I7: a live flow's result is never claimed.
          check(probe.outcome == "null") { "I7: resume@$index returned ${probe.outcome} while $before" }
        }
      }
      "concurrentRefresh" -> {
        val probe = Probe("refresh@$index").also { liveProbes += it }
        harness.concurrentRefresh(CallOptions.forCall(++calls, insecure = true, authMethod = "post"), probe)
      }
      else -> error("Unknown event ${event.name}")
    }
    if (invariants) {
      check(liveProbes.all { it.settlements <= 1 }) { "I1: a promise settled twice after ${event.name}@$index: $liveProbes" }
      val codes = harness.exchanges.groupingBy { it.code }.eachCount()
      check(codes.values.all { it <= 1 }) { "I2: a code was exchanged twice after ${event.name}@$index: $codes" }
      if (before == FlowState.Settled && event.name in AFTER_SETTLED) {
        // I5: nothing changes once the flow has settled.
        check(harness.state == FlowState.Settled) { "I5: ${event.name}@$index moved a settled flow to ${harness.state}" }
        check(harness.exchanges.size == exchangesBefore) { "I5: ${event.name}@$index started an exchange" }
        check(liveProbes.take(settlementsBefore.size).map { it.settlements } == settlementsBefore) {
          "I5: ${event.name}@$index settled a promise"
        }
        check(harness.ignored + runnerIgnored > ignoredBefore) { "I5: ${event.name}@$index was not ignored" }
      }
    }
  }

  private fun start(event: FlowEvent, label: String): Probe {
    val kind = if (event.params["flow"] == "logout") FlowKind.Logout else FlowKind.Authorize
    val skip = event.params["skipCodeExchange"] == "true"
    val policy = IssuerPolicy(EXPECTED_ISSUER, required = event.params["issRequired"] == "true")
    val probe = Probe(label).also { liveProbes += it }
    if (kind == FlowKind.Authorize) lastSkip = skip
    harness.start(kind, skip, policy, CallOptions.forCall(++calls), probe)
    if (probe.settlements == 0) {
      // Accepted: the browser this flow opens belongs to a new attempt with its own code.
      if (attempt > 0) {
        previousKind = attemptKind
        previousPolicy = attemptPolicy
      }
      attempt++
      attemptKind = kind
      attemptPolicy = policy
    }
    return probe
  }

  /** The launch a browser result was produced for: its attempt number, flow kind and issuer policy. */
  private class Launch(val attempt: Int, val kind: FlowKind, val policy: IssuerPolicy) {
    val state get() = "state-$attempt"
  }

  private fun current() = Launch(attempt, attemptKind, attemptPolicy)

  private fun launch(event: FlowEvent, index: Int): Launch =
    if (event.params["launch"] == "previous") {
      val kind = checkNotNull(previousKind) { "${event.name}@$index names a previous launch, but fewer than two were accepted" }
      Launch(attempt - 1, kind, previousPolicy)
    } else {
      current()
    }

  // An Auth Tab result code goes through the activity's own mapping, with a result URI that
  // would pass as that launch's redirect, so a code mapped like RESULT_OK reaches the exchange.
  private fun resultCode(code: String, launch: Launch) {
    val resultCode =
      when (code) {
        "verificationFailed" -> AuthTabIntent.RESULT_VERIFICATION_FAILED
        "verificationTimedOut" -> AuthTabIntent.RESULT_VERIFICATION_TIMED_OUT
        else -> AuthTabIntent.RESULT_UNKNOWN_CODE
      }
    deliver(AuthTabResults.outcome(resultCode, hasResultUri = true) { redirectOutcome(mapOf("state" to "match"), launch) }, launch)
  }

  private fun redirect(params: Map<String, String>, launch: Launch) {
    deliver(redirectOutcome(params, launch), launch)
  }

  private fun redirectOutcome(params: Map<String, String>, launch: Launch): RedirectOutcome {
    val iss =
      when (params["iss"]) {
        "match" -> EXPECTED_ISSUER
        "mismatch" -> "https://attacker.example"
        else -> null
      }
    val error = params["error"]?.let { RedirectError(it, "The provider returned $it") }
    val state =
      when (params["state"] ?: "match") {
        "match" -> launch.state
        "mismatch" -> "state-from-elsewhere"
        else -> null
      }
    return RedirectOutcome.Redirect(
      error = error,
      state = state,
      // Compared by the browser activity with the request it saved for that launch.
      stateMatches = state == launch.state,
      iss = iss,
      requestPolicy = launch.policy,
      result = "result:code-${launch.attempt}",
    )
  }

  private fun deliver(outcome: RedirectOutcome, launch: Launch) {
    // As RNAppAuthActivity settles: a cancel and any logout result are never kept for recovery.
    val recoverable = launch.kind == FlowKind.Authorize && outcome !is RedirectOutcome.UserCancelled
    // Produced by that launch's browser, so addressed to it.
    val delivery = Delivery(FakeIntent("code-${launch.attempt}", ++intents), launch.state, launch.kind, outcome, recoverable)
    // The sink offers to the stash first, then hands the result to the live module.
    if (delivery.recoverable) harness.stash.offer(delivery)
    harness.deliver(delivery)
  }

  private fun checkEnd() {
    val unsettled = liveProbes.filter { it.settlements == 0 }
    if (harness.state.isLive()) {
      check(unsettled.size == 1) { "I1: with a live flow exactly one promise is pending, not $unsettled" }
    } else {
      check(unsettled.isEmpty()) { "I1: no live flow, yet promises are pending: $unsettled" }
    }
    check(processDeaths <= 1)
  }

  companion object {
    const val EXPECTED_ISSUER = "https://issuer.example"
    private val AFTER_SETTLED = setOf("presented", "presentFailed", "redirect", "userCancel", "cancel", "resultCode", "lateEvent")

    fun FlowState.isLive() =
      this == FlowState.Launching || this == FlowState.AwaitingRedirect ||
        this == FlowState.Validating || this == FlowState.Exchanging

    /** The fixture's state names. */
    fun FlowState.fixtureName(): String = name.replaceFirstChar { it.lowercase() }

    /** Checks a run against a sequence's expectations; returns the mismatches. */
    fun check(fixture: FlowFixture, sequence: JsonObject, result: RunResult): List<String> {
      val problems = mutableListOf<String>()
      val expect = fixture.expectations(sequence)
      fun mismatch(what: String, expected: Any?, actual: Any?) {
        if (expected != actual) problems += "$what: expected $expected, got $actual"
      }
      expect.get("settled")?.asJsonObject?.let { settled ->
        val probe = result.settled
        if (probe == null) {
          problems += "settled: no start after the last process death"
        } else {
          mismatch("settled.count", settled.get("count").asInt, probe.settlements)
          mismatch("settled.kind", settled.get("kind").asString, if (probe.code == null) "ok" else "error")
          settled.get("code")?.let { mismatch("settled.code", it.asString, probe.code) }
        }
      }
      expect.get("earlierSettled")?.asJsonArray?.let { earlier ->
        mismatch("earlierSettled.size", earlier.size(), result.earlierSettled.size)
        earlier.zip(result.earlierSettled).forEachIndexed { i, (expected, probe) ->
          val settled = expected.asJsonObject
          mismatch("earlierSettled[$i].count", settled.get("count").asInt, probe.settlements)
          mismatch("earlierSettled[$i].kind", settled.get("kind").asString, if (probe.code == null) "ok" else "error")
          settled.get("code")?.let { mismatch("earlierSettled[$i].code", it.asString, probe.code) }
        }
      }
      expect.get("secondStart")?.asJsonObject?.let {
        mismatch("secondStart.code", it.get("code").asString, result.secondStart?.code)
        mismatch("secondStart.count", 1, result.secondStart?.settlements)
      }
      expect.get("exchanges")?.let { mismatch("exchanges", it.asInt, result.exchanges.size) }
      expect.get("ignored")?.let { mismatch("ignored", it.asInt, result.ignored) }
      expect.get("resume")?.let { outcomes ->
        mismatch("resume", outcomes.asJsonArray.map(JsonElement::getAsString), result.resumes.map { it.outcome })
      }
      expect.get("cancelReturned")?.let { returned ->
        mismatch("cancelReturned", returned.asJsonArray.map(JsonElement::getAsBoolean), result.cancelReturned)
      }
      expect.get("exchangeOptionsUnchanged")?.let {
        val unchanged = result.exchanges.isNotEmpty() && result.exchanges.all { record -> record.used == record.expected }
        mismatch("exchangeOptionsUnchanged", it.asBoolean, unchanged)
      }
      expect.get("finalState")?.let { mismatch("finalState", it.asString, result.finalState.fixtureName()) }
      return problems
    }

    /**
     * A random sequence from the fixture's vocabulary: [minEvents]..[maxEvents] events, `exchange`
     * only while an exchange is in flight, at most one `processDeath`. Events are generated one at a
     * time against the running harness, so `exchange` can follow the real state.
     */
    fun runRandom(harness: FlowHarness, random: Random, minEvents: Int, maxEvents: Int): List<FlowEvent> {
      val runner = FlowSequenceRunner(harness, invariants = true)
      val events = mutableListOf<FlowEvent>()
      val length = random.nextInt(minEvents, maxEvents + 1)
      var died = false
      while (events.size < length) {
        val event = randomEvent(random, harness, died)
        if (event.name == "processDeath") died = true
        events += event
        try {
          runner.step(event, events.size - 1)
        } catch (error: Throwable) {
          throw AssertionError("${error.message}\nEvents: $events", error)
        }
      }
      try {
        runner.checkEnd()
      } catch (error: Throwable) {
        throw AssertionError("${error.message}\nEvents: $events", error)
      }
      return events
    }

    private fun randomEvent(random: Random, harness: FlowHarness, died: Boolean): FlowEvent {
      if (harness.hasPendingExchange && harness.state == FlowState.Exchanging && random.nextInt(3) == 0) {
        val ok = random.nextBoolean()
        return FlowEvent("exchange", if (ok) mapOf("result" to "ok") else mapOf("result" to "error", "code" to "invalid_grant"))
      }
      val names = PICKABLE.filter { it != "processDeath" || !died }
      return when (val name = names[random.nextInt(names.size)]) {
        "start", "startAgain" ->
          FlowEvent(
            name,
            mapOf(
              "flow" to if (random.nextInt(4) == 0) "logout" else "authorize",
              "skipCodeExchange" to random.nextBoolean().toString(),
              "issRequired" to random.nextBoolean().toString(),
            ),
          )
        "presentFailed" -> FlowEvent(name, mapOf("reason" to listOf("browserNotFound", "sessionStartFailed").random(random)))
        "redirect" -> {
          val params =
            mutableMapOf(
              "state" to listOf("match", "match", "mismatch", "absent").random(random),
              "iss" to listOf("match", "mismatch", "absent").random(random),
            )
          if (random.nextInt(4) == 0) params["error"] = "access_denied"
          FlowEvent(name, params)
        }
        "resultCode" -> FlowEvent(name, mapOf("code" to listOf("verificationFailed", "verificationTimedOut", "unknown").random(random)))
        else -> FlowEvent(name)
      }
    }

    private val PICKABLE =
      listOf(
        "start", "start", "startAgain", "presented", "presented", "presentFailed", "redirect", "redirect",
        "userCancel", "cancel", "resultCode", "processDeath", "resume", "resume", "concurrentRefresh", "lateEvent",
      )
  }
}
