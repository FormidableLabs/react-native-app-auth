package com.rnappauth.flow

import androidx.browser.auth.AuthTabIntent
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.rnappauth.browser.AuthTabResults
import com.rnappauth.browser.AwaitedRedirect
import com.rnappauth.browser.RedirectForwarding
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
        "appReturned" to emptyMap(),
        "cancel" to emptyMap(),
        "resultCode" to mapOf("code" to setOf("verificationFailed", "verificationTimedOut", "unknown"), "launch" to LAUNCHES),
        "exchange" to mapOf("result" to setOf("ok", "error"), "code" to emptySet()),
        "processDeath" to emptyMap(),
        "resume" to emptyMap(),
        "concurrentRefresh" to emptyMap(),
        "lateEvent" to emptyMap(),
        "reload" to emptyMap(),
        "discovered" to emptyMap(),
      )

    val PLATFORMS = setOf("android", "ios")

    val KNOWN_EXPECTATIONS =
      setOf("settled", "earlierSettled", "secondStart", "exchanges", "ignored", "resume", "cancelReturned", "exchangeOptionsUnchanged", "finalState")

    private fun startParams() =
      mapOf(
        "flow" to setOf("authorize", "logout"),
        "skipCodeExchange" to setOf("true", "false"),
        "issRequired" to setOf("true", "false"),
        "discovery" to setOf("ok", "error"),
        "discoveryPending" to setOf("true", "false"),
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
 *
 * With [invariants] on (the random run), every event is also checked against I1–I8 and against a
 * [FlowModel], and every rejection code must be one of [allowedCodes].
 */
internal class FlowSequenceRunner(
  private val harness: FlowHarness,
  private val invariants: Boolean = false,
  private val allowedCodes: Set<String> = emptySet(),
) {
  private val model = if (invariants) FlowModel(android = true) else null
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
  private var runnerIgnored = 0

  // Process deaths and reloads so far, and the first one each launch delivered a result in.
  private var epoch = 0
  private val deliveredIn = mutableMapOf<Int, Int>()
  private var heldDiscoveries = 0

  // The last recoverable redirect offered to the stash; the stash keeps only the newest offer.
  private var stashed: Pair<Map<String, String>, Launch>? = null

  private var settledProbe: Probe? = null
  private val startProbes = mutableListOf<Probe>()
  private var secondStart: Probe? = null
  private val resumes = mutableListOf<Probe>()
  private val cancelReturned = mutableListOf<Boolean>()

  // Probes created since the last process death or reload; earlier promises died with them.
  private val liveProbes = mutableListOf<Probe>()

  val hasPreviousLaunch get() = previousKind != null
  val resets get() = epoch
  val heldDiscoveryCount get() = heldDiscoveries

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

  fun step(event: FlowEvent, index: Int) {
    val before = harness.state
    val ignoredBefore = harness.ignored + runnerIgnored
    val probesBefore = liveProbes.toList()
    val settlementsBefore = liveProbes.map { it.settlements }
    val exchangesBefore = harness.exchanges.size
    // The redirect this event handed to the system, as the parameters and launch it was made from.
    var handed: Pair<Map<String, String>, Launch>? = null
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
      "redirect" ->
        handed =
          if (event.params["launch"] == "previous") receive(event.params, launch(event, index)) else redirect(event.params, launch(event, index))
      "lateEvent" -> handed = redirect(mapOf("state" to "match"), current())
      "userCancel" -> deliver(RedirectOutcome.UserCancelled("User cancelled flow"), launch(event, index))
      // RNAppAuthActivity resumes with no redirect and settles only its own launch.
      "appReturned" -> if (harness.state == FlowState.AwaitingRedirect) deliver(RedirectOutcome.UserCancelled("The browser was closed"), current())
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
        harness.processDeath()
        forgetPromises()
      }
      "reload" -> {
        harness.reload()
        forgetPromises()
      }
      "discovered" -> {
        check(heldDiscoveries > 0) { "discovered@$index with no discovery held" }
        heldDiscoveries--
        harness.discovered()
      }
      "resume" -> {
        val probe = Probe("resume@$index").also { liveProbes += it; resumes += it }
        harness.resume(lastSkip, CallOptions.forCall(++calls), probe)
        // A claim takes the stash's one result, which is the last recoverable one offered.
        if (probe.outcome != "null") handed = stashed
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
    if (!invariants) return
    val at = "${event.name}@$index"
    val reset = event.name == "processDeath" || event.name == "reload"
    val newExchanges = harness.exchanges.size - exchangesBefore
    // Promises that settled during this event, the new ones included.
    val settledNow = if (reset) emptyList() else liveProbes.filterIndexed { i, probe -> probe.settlements > (settlementsBefore.getOrNull(i) ?: 0) }
    check(liveProbes.all { it.settlements <= 1 }) { "I1: a promise settled twice after $at: $liveProbes" }
    val codes = harness.exchanges.groupingBy { it.code }.eachCount()
    check(codes.values.all { it <= 1 }) { "I2: a code was exchanged twice after $at: $codes" }
    if ((event.name == "start" || event.name == "startAgain") && before.isLive()) {
      // I3: a second flow is refused and the first one is left alone.
      val refused = liveProbes.last()
      check(refused.code == FlowModel.IN_PROGRESS && refused.settlements == 1) { "I3: $at while $before gave $refused" }
      check(harness.state == before && newExchanges == 0) { "I3: $at moved the flow in flight from $before to ${harness.state}" }
      check(probesBefore.map { it.settlements } == settlementsBefore) { "I3: $at settled the flow in flight" }
    }
    handed?.let { (params, delivered) ->
      val error = params["error"]
      val iss = params["iss"]
      when {
        (params["state"] ?: "match") != "match" -> {
          check(newExchanges == 0) { "I4: $at with state=${params["state"]} started an exchange" }
          check(settledNow.all { it.code == FlowModel.AUTHENTICATION_ERROR || it.code == FlowModel.END_SESSION_FAILED }) {
            "I4: $at with state=${params["state"]} settled $settledNow"
          }
        }
        error != null -> {
          // I4: an error parameter never reaches the exchange, and maps to its OAuth code only once
          // the state and, for authorize, the issuer (I8) pass.
          val issuerFails =
            delivered.kind == FlowKind.Authorize &&
              ((iss == "mismatch" && delivered.policy.expectedIssuer != null) ||
                ((iss == null || iss == "absent") && delivered.policy.required))
          val expected = if (issuerFails) FlowModel.AUTHENTICATION_ERROR else error
          check(newExchanges == 0) { "I4: $at with error=$error started an exchange" }
          check(settledNow.all { it.code == expected }) { "I4: $at with error=$error settled $settledNow" }
        }
        delivered.kind != FlowKind.Authorize -> Unit
        iss == "mismatch" && delivered.policy.expectedIssuer != null -> {
          check(newExchanges == 0) { "I8: $at with iss=mismatch started an exchange" }
          check(settledNow.all { it.code == FlowModel.AUTHENTICATION_ERROR }) { "I8: $at with iss=mismatch settled $settledNow" }
        }
        (iss == null || iss == "absent") && delivered.policy.required -> {
          check(newExchanges == 0) { "I8: $at without the required iss started an exchange" }
          check(settledNow.all { it.code == FlowModel.AUTHENTICATION_ERROR }) { "I8: $at without the required iss settled $settledNow" }
        }
      }
    }
    // I6: every exchange used the options of the call whose flow it completes.
    check(harness.exchanges.all { it.expected != null && it.used == it.expected }) { "I6: after $at an exchange used another call's options" }
    for (probe in settledNow) {
      val code = probe.code ?: continue
      check(code in allowedCodes) { "Codes: $at settled ${probe.label} with $code, which is not a code of this platform" }
    }
    if (before == FlowState.Settled && event.name in AFTER_SETTLED) {
      // I5: nothing changes once the flow has settled.
      check(harness.state == FlowState.Settled) { "I5: $at moved a settled flow to ${harness.state}" }
      check(newExchanges == 0) { "I5: $at started an exchange" }
      check(liveProbes.take(settlementsBefore.size).map { it.settlements } == settlementsBefore) { "I5: $at settled a promise" }
      check(harness.ignored + runnerIgnored > ignoredBefore) { "I5: $at was not ignored" }
    }
    model?.let { compareWithModel(it, event, index) }
  }

  private fun compareWithModel(model: FlowModel, event: FlowEvent, index: Int) {
    model.step(event, index)
    val at = "${event.name}@$index"
    check(harness.state == model.state) { "Model: after $at the state is ${harness.state}, the model says ${model.state}" }
    check(harness.exchanges.map { it.code } == model.exchanges) {
      "Model: after $at the exchanges are ${harness.exchanges.map { it.code }}, the model says ${model.exchanges}"
    }
    check(liveProbes.toString() == model.probes.toString()) { "Model: after $at the promises are $liveProbes, the model says ${model.probes}" }
    check(cancelReturned == model.cancelReturned) { "Model: after $at cancel returned $cancelReturned, the model says ${model.cancelReturned}" }
    check(harness.ignored + runnerIgnored == model.ignored) {
      "Model: after $at ${harness.ignored + runnerIgnored} events were ignored, the model says ${model.ignored}"
    }
  }

  private fun forgetPromises() {
    epoch++
    heldDiscoveries = 0
    liveProbes.clear()
    startProbes.clear()
    settledProbe = null
  }

  private fun start(event: FlowEvent, label: String): Probe {
    val kind = if (event.params["flow"] == "logout") FlowKind.Logout else FlowKind.Authorize
    val skip = event.params["skipCodeExchange"] == "true"
    val policy = IssuerPolicy(EXPECTED_ISSUER, required = event.params["issRequired"] == "true")
    val discovery = DiscoveryPlan(pending = event.params["discoveryPending"] == "true", fails = event.params["discovery"] == "error")
    val probe = Probe(label).also { liveProbes += it }
    if (kind == FlowKind.Authorize) lastSkip = skip
    harness.start(kind, skip, policy, CallOptions.forCall(++calls), probe, discovery)
    if (probe.code != FlowModel.IN_PROGRESS) {
      // Accepted: the browser this flow opens belongs to a new attempt with its own code.
      if (attempt > 0) {
        previousKind = attemptKind
        previousPolicy = attemptPolicy
      }
      attempt++
      attemptKind = kind
      attemptPolicy = policy
      if (discovery.pending) heldDiscoveries++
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

  /**
   * Whether the launch a result would be produced for may still deliver one: a launch's browser
   * delivers into one process or module, so after that one died or reloaded it sends nothing more.
   */
  fun canDeliver(previous: Boolean): Boolean {
    val launch = if (previous) attempt - 1 else attempt
    val first = deliveredIn[launch] ?: return true
    return first == epoch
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
    if (launch.kind == FlowKind.Authorize) stashed = null
    deliver(AuthTabResults.outcome(resultCode, hasResultUri = true) { redirectOutcome(mapOf("state" to "match"), launch) }, launch)
  }

  private fun redirect(params: Map<String, String>, launch: Launch): Pair<Map<String, String>, Launch> {
    if (launch.kind == FlowKind.Authorize) stashed = params to launch
    deliver(redirectOutcome(params, launch), launch)
    return params to launch
  }

  /**
   * An earlier launch's redirect on the Custom Tabs path, which reaches RNAppAuthRedirectActivity
   * with nothing but its URL, the redirect URL every launch here shares. The receiver forwards it
   * only as RedirectForwarding decides. Forwarded while a flow owns the browser step (one without
   * `state`), RNAppAuthActivity parses it against that flow's request and delivers it as that
   * launch's result; forwarded with no such flow (the process died or JS reloaded), it reaches the
   * earlier launch's own activity. (An Auth Tab result is addressed by its launcher's key instead,
   * so it never needs this.)
   */
  private fun receive(params: Map<String, String>, launch: Launch): Pair<Map<String, String>, Launch>? {
    val urlState = (redirectOutcome(params, launch) as RedirectOutcome.Redirect).state
    val awaited = harness.awaitedRedirectState()
    if (!RedirectForwarding.forward(listOfNotNull(urlState), REDIRECT_URL, awaited?.let { AwaitedRedirect(it, REDIRECT_URL, harness.state == FlowState.AwaitingRedirect) })) {
      runnerIgnored++
      return null
    }
    if (awaited == null) return redirect(params, launch)
    val owner = current()
    check(awaited == owner.state) { "The flow that owns the browser step is not the current launch" }
    val parsed = redirectOutcome(params, launch) as RedirectOutcome.Redirect
    deliver(
      RedirectOutcome.Redirect(parsed.error, urlState, urlState == owner.state, parsed.iss, owner.policy, parsed.result),
      owner,
    )
    return params to owner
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
    deliveredIn.getOrPut(launch.attempt) { epoch }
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
  }

  companion object {
    const val EXPECTED_ISSUER = "https://issuer.example"
    private const val REDIRECT_URL = "com.example:/callback"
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
     * A random sequence from the fixture's vocabulary, [minEvents]..[maxEvents] events long,
     * generated one event at a time against the running harness. With probability [USEFUL_ODDS] the
     * next event is one that moves the current state on; otherwise any event. `exchange` comes only
     * while an exchange is in flight, `discovered` only while a discovery is held, at most
     * [MAX_RESETS] process deaths and reloads, and a browser result only for a launch whose browser
     * has not yet delivered into an earlier process or module.
     */
    fun runRandom(
      harness: FlowHarness,
      random: Random,
      minEvents: Int,
      maxEvents: Int,
      allowedCodes: Set<String>,
      reach: Reach = Reach(),
    ): List<FlowEvent> {
      val runner = FlowSequenceRunner(harness, invariants = true, allowedCodes = allowedCodes)
      val events = mutableListOf<FlowEvent>()
      val length = random.nextInt(minEvents, maxEvents + 1)
      try {
        while (events.size < length) {
          val event = randomEvent(random, harness, runner)
          events += event
          val before = harness.state
          runner.step(event, events.size - 1)
          reach.record(event, before, harness.state, runner)
        }
        runner.checkEnd()
      } catch (error: Throwable) {
        throw AssertionError("${error.message}\nEvents: $events", error)
      }
      reach.sequences++
      return events
    }

    private fun randomEvent(random: Random, harness: FlowHarness, runner: FlowSequenceRunner): FlowEvent {
      val state = harness.state
      if (harness.hasPendingExchange && state == FlowState.Exchanging && random.nextInt(3) > 0) {
        val ok = random.nextBoolean()
        return FlowEvent("exchange", if (ok) mapOf("result" to "ok") else mapOf("result" to "error", "code" to "invalid_grant"))
      }
      if (state == FlowState.Launching && runner.heldDiscoveryCount > 0 && random.nextBoolean()) return FlowEvent("discovered")
      while (true) {
        val names = if (random.nextDouble() < USEFUL_ODDS) USEFUL.getValue(state) else PICKABLE
        val event = eventNamed(names[random.nextInt(names.size)], random, runner) ?: continue
        return event
      }
    }

    // Null when the event cannot come now; the caller picks again.
    private fun eventNamed(name: String, random: Random, runner: FlowSequenceRunner): FlowEvent? =
      when (name) {
        "start", "startAgain" -> {
          val params =
            mutableMapOf(
              "flow" to if (random.nextInt(4) == 0) "logout" else "authorize",
              "skipCodeExchange" to (random.nextInt(4) == 0).toString(),
              "issRequired" to random.nextBoolean().toString(),
            )
          if (random.nextDouble() < 0.15) params["discoveryPending"] = "true"
          if (random.nextDouble() < 0.1) params["discovery"] = "error"
          FlowEvent(name, params)
        }
        "presentFailed" -> FlowEvent(name, mapOf("reason" to listOf("browserNotFound", "sessionStartFailed").random(random)))
        "processDeath", "reload" -> if (runner.resets < MAX_RESETS) FlowEvent(name) else null
        "discovered" -> if (runner.heldDiscoveryCount > 0) FlowEvent(name) else null
        "lateEvent" -> if (runner.canDeliver(previous = false)) FlowEvent(name) else null
        // A redirect the current launch would accept.
        "goodRedirect" -> if (runner.canDeliver(previous = false)) FlowEvent("redirect", mapOf("state" to "match", "iss" to "match")) else null
        "redirect", "userCancel", "resultCode" -> {
          val previous = runner.hasPreviousLaunch && random.nextDouble() < 0.15
          if (!runner.canDeliver(previous)) {
            null
          } else {
            val params = mutableMapOf<String, String>()
            if (previous) params["launch"] = "previous"
            when (name) {
              "redirect" -> {
                params["state"] = listOf("match", "match", "match", "match", "mismatch", "absent").random(random)
                params["iss"] = listOf("match", "match", "match", "mismatch", "absent", "absent").random(random)
                if (random.nextInt(6) == 0) params["error"] = "access_denied"
              }
              "resultCode" -> params["code"] = listOf("verificationFailed", "verificationTimedOut", "unknown").random(random)
            }
            FlowEvent(name, params)
          }
        }
        else -> FlowEvent(name)
      }

    private const val USEFUL_ODDS = 0.6
    private const val MAX_RESETS = 3

    private val PICKABLE =
      listOf(
        "start", "start", "startAgain", "presented", "presented", "presentFailed", "redirect", "redirect",
        "userCancel", "appReturned", "cancel", "resultCode", "processDeath", "reload", "resume", "resume", "concurrentRefresh",
        "lateEvent", "discovered",
      )

    // Events that move each state on, or probe what it must refuse.
    private val USEFUL: Map<FlowState, List<String>> =
      mapOf(
        FlowState.Idle to listOf("start", "start", "resume", "redirect"),
        FlowState.Launching to listOf("presented", "presented", "presented", "presented", "presented", "presentFailed", "cancel", "startAgain", "reload"),
        FlowState.AwaitingRedirect to listOf("goodRedirect", "goodRedirect", "goodRedirect", "redirect", "redirect", "userCancel", "appReturned", "resultCode", "cancel", "processDeath", "reload", "startAgain"),
        FlowState.Validating to listOf("redirect"),
        FlowState.Exchanging to listOf("startAgain", "processDeath", "reload", "redirect", "resume"),
        FlowState.Orphaned to listOf("resume", "resume", "start", "redirect"),
        FlowState.Settled to listOf("start", "redirect", "lateEvent", "resume", "cancel"),
      )
  }
}

/** How often the random run reached each state, each event and a few rare situations. */
internal class Reach {
  var sequences = 0
  val states = sortedMapOf<String, Int>()
  val events = sortedMapOf<String, Int>()
  val situations = sortedMapOf<String, Int>()

  fun record(event: FlowEvent, before: FlowState, after: FlowState, runner: FlowSequenceRunner) {
    with(FlowSequenceRunner) { states.merge(after.fixtureName(), 1, Int::plus) }
    events.merge(event.name, 1, Int::plus)
    fun saw(what: String) = situations.merge(what, 1, Int::plus)
    if (event.params["launch"] == "previous") saw("previousLaunch")
    if ((event.name == "processDeath" || event.name == "reload") && runner.resets == 2) saw("secondReset")
    if (event.params["discoveryPending"] == "true" && after != FlowState.Idle) saw("discoveryPending")
    if ((event.name == "start" || event.name == "startAgain") && with(FlowSequenceRunner) { before.isLive() }) saw("refusedStart")
    if (event.name == "resume" && before == FlowState.Orphaned) saw("resumeClaimed")
    if (before != FlowState.Exchanging && after == FlowState.Exchanging) saw("exchangeStarted")
  }

  override fun toString(): String = "sequences=$sequences states=$states events=$events situations=$situations"
}
