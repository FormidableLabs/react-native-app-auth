package com.rnappauth.flow

/**
 * The reference model of the interactive flow, written from test-fixtures/flow-sequences.json (its
 * event notes and I1–I8), not from FlowCoordinator. It takes the fixture's events and predicts every
 * observable: the state, how each promise settled, the exchanges, the ignored count and the return
 * value of each cancel. The random run checks the system under test against it after every event,
 * and the model must predict every fixed row, which checks the model against the fixture first.
 *
 * [android] selects the platform: on Android a result for no flow is kept for `resume`; on iOS
 * nothing outlives a process death or a reload, and `resume` always resolves null.
 */
internal class FlowModel(private val android: Boolean) {
  /** An accepted start: the launch its browser belongs to. Attempt 0 stands for "no start yet". */
  private class Attempt(val id: Int, val kind: FlowKind, val issRequired: Boolean, val hasIssuer: Boolean) {
    val code get() = "code-$id"
  }

  private class ModelFlow(val probe: Probe, val kind: FlowKind, val skip: Boolean, val attempt: Attempt) {
    var state = FlowState.Launching
  }

  /** A browser result: the launch it was produced for and what it says. */
  private class Result(val attempt: Attempt, val event: FlowEvent)

  private class Discovery(val flow: ModelFlow, val fails: Boolean)

  private val noStart = Attempt(0, FlowKind.Authorize, issRequired = false, hasIssuer = false)
  private var attempts = 0
  private var current = noStart
  private var previous: Attempt? = null
  private var lastSkip = false

  private var flow: ModelFlow? = null
  private var orphan: Result? = null

  // The flow of the last browser launch requested in this process or module, if any.
  private var launched: ModelFlow? = null
  private val discoveries = ArrayDeque<Discovery>()

  var ignored = 0
    private set
  val exchanges = mutableListOf<String>()
  val cancelReturned = mutableListOf<Boolean>()
  val resumes = mutableListOf<Probe>()

  /** Promises created since the last process death or reload, in order. */
  val probes = mutableListOf<Probe>()
  val startProbes = mutableListOf<Probe>()
  var secondStart: Probe? = null
    private set

  val state: FlowState
    get() {
      val flow = flow
      return when {
        flow != null && flow.state != FlowState.Settled -> flow.state
        orphan != null -> FlowState.Orphaned
        flow != null -> FlowState.Settled
        else -> FlowState.Idle
      }
    }

  val pendingDiscoveries: Int get() = discoveries.size

  fun step(event: FlowEvent, index: Int) {
    when (event.name) {
      "start" -> start(event, Probe("start@$index")).also { startProbes += it }
      "startAgain" -> secondStart = start(event, Probe("startAgain@$index"))
      "presented" -> presented()
      "presentFailed" -> presentFailed(event.params["reason"])
      "redirect", "userCancel", "resultCode" -> {
        val result = Result(target(event), event)
        val live = flow
        if (android && reachesWaitingFlow(event) && live != null && live.state == FlowState.AwaitingRedirect) validate(live, result) else deliver(result)
      }
      "appReturned" -> if (state == FlowState.AwaitingRedirect) deliver(Result(current, FlowEvent("userCancel")))
      "lateEvent" -> deliver(Result(current, FlowEvent("redirect", mapOf("state" to "match"))))
      "cancel" -> cancel()
      "exchange" -> {
        val live = checkNotNull(flow?.takeIf { it.state == FlowState.Exchanging }) { "exchange@$index with no exchange in flight" }
        if (event.params["result"] == "error") settle(live, event.params["code"] ?: "invalid_grant") else settle(live, null)
      }
      "processDeath" -> reset(keepStash = false)
      "reload" -> reset(keepStash = android)
      "resume" -> resume(Probe("resume@$index"))
      "concurrentRefresh" -> Probe("refresh@$index").also { probes += it }.resolve("refreshed")
      "discovered" -> discovered()
      else -> error("Unknown event ${event.name}")
    }
  }

  /** What the model predicts for a whole sequence, in the runner's terms, for the fixture's check. */
  fun result(): RunResult {
    val options = CallOptions.forCall(0)
    return RunResult(
      startProbes.lastOrNull(),
      startProbes.dropLast(1),
      secondStart,
      exchanges.map { ExchangeRecord(it, options, options) },
      ignored,
      resumes,
      cancelReturned,
      state,
    )
  }

  private fun isLive(flow: ModelFlow?) = flow != null && flow.state != FlowState.Settled

  private fun start(event: FlowEvent, probe: Probe): Probe {
    probes += probe
    val kind = if (event.params["flow"] == "logout") FlowKind.Logout else FlowKind.Authorize
    val skip = event.params["skipCodeExchange"] == "true"
    if (kind == FlowKind.Authorize) lastSkip = skip
    if (isLive(flow)) {
      // I3: the flow in flight is left alone.
      probe.reject(IN_PROGRESS)
      return probe
    }
    // A new flow drops a result kept for resume: the app has moved on.
    orphan = null
    previous = if (attempts > 0) current else null
    current = Attempt(++attempts, kind, issRequired = event.params["issRequired"] == "true", hasIssuer = true)
    val started = ModelFlow(probe, kind, skip && kind == FlowKind.Authorize, current)
    flow = started
    val fails = event.params["discovery"] == "error"
    when {
      event.params["discoveryPending"] == "true" -> discoveries.addLast(Discovery(started, fails))
      fails -> settle(started, SERVICE_CONFIGURATION_FETCH_ERROR)
      else -> launched = started
    }
    return probe
  }

  private fun discovered() {
    val discovery = discoveries.removeFirst()
    val waiting = discovery.flow
    val stillLaunching = waiting === flow && waiting.state == FlowState.Launching
    when {
      discovery.fails && stillLaunching -> settle(waiting, SERVICE_CONFIGURATION_FETCH_ERROR)
      // The failure reaches a flow that is no longer launching.
      discovery.fails -> ignored++
      stillLaunching -> launched = waiting
      // A cancelled flow opens no browser.
      else -> Unit
    }
  }

  // The browser of the last launch reports; only the flow that is still launching takes it.
  private fun presented() {
    val launch = launched
    if (launch != null && launch === flow && launch.state == FlowState.Launching) {
      launch.state = FlowState.AwaitingRedirect
    } else {
      ignored++
    }
  }

  private fun presentFailed(reason: String?) {
    val launch = launched
    if (launch == null || launch !== flow || launch.state != FlowState.Launching) {
      ignored++
      return
    }
    val code =
      when {
        reason == "sessionStartFailed" && launch.kind == FlowKind.Logout -> END_SESSION_FAILED
        reason == "sessionStartFailed" -> AUTHENTICATION_FAILED
        else -> BROWSER_NOT_FOUND
      }
    settle(launch, code)
  }

  // Android: an earlier launch's redirect without `state` reaches the receiver, which hands it to the
  // flow that waits for its redirect.
  private fun reachesWaitingFlow(event: FlowEvent) =
    event.name == "redirect" && event.params["launch"] == "previous" && event.params["state"] == "absent"

  private fun target(event: FlowEvent): Attempt =
    if (event.params["launch"] == "previous") checkNotNull(previous) { "${event.name} names a previous launch, but fewer than two were accepted" } else current

  private fun deliver(result: Result) {
    val live = flow
    // A cancel and any logout result are never kept for recovery.
    val recoverable = result.attempt.kind == FlowKind.Authorize && result.event.name != "userCancel"
    when {
      live == null && android && recoverable -> orphan = result
      live != null && live.state == FlowState.AwaitingRedirect && live.attempt === result.attempt -> validate(live, result)
      // A duplicate, a late result, one for another launch, or one with no flow to take it.
      else -> ignored++
    }
  }

  private fun cancel() {
    val live = flow
    if (live != null && (live.state == FlowState.Launching || live.state == FlowState.AwaitingRedirect)) {
      settle(live, FLOW_CANCELLED)
      cancelReturned += true
    } else {
      ignored++
      cancelReturned += false
    }
  }

  private fun resume(probe: Probe) {
    probes += probe
    resumes += probe
    val kept = orphan
    if (!android || isLive(flow) || kept == null) {
      // I7: nothing to claim, or a live flow owns the result.
      probe.resolve(null)
      return
    }
    orphan = null
    val recovered = ModelFlow(probe, FlowKind.Authorize, lastSkip, kept.attempt)
    flow = recovered
    validate(recovered, kept)
  }

  // Everything in memory is gone; on Android a reload keeps the process, and with it the stash.
  private fun reset(keepStash: Boolean) {
    flow = null
    launched = null
    discoveries.clear()
    if (!keepStash) orphan = null
    probes.clear()
    startProbes.clear()
    secondStart = null
  }

  private fun validate(target: ModelFlow, result: Result) {
    val event = result.event
    val failure: String? =
      when (event.name) {
        "userCancel" -> USER_CANCELLED
        // An Auth Tab result code that is not a redirect.
        "resultCode" -> redirectFailure(target)
        else ->
          when {
            // I4: an error parameter wins over the state check.
            event.params["error"] != null -> event.params["error"]
            (event.params["state"] ?: "match") != "match" -> redirectFailure(target)
            target.kind == FlowKind.Authorize -> issuerFailure(target, event.params["iss"])
            else -> null
          }
      }
    when {
      failure != null -> settle(target, failure)
      target.kind == FlowKind.Logout || target.skip -> settle(target, null)
      else -> {
        target.state = FlowState.Exchanging
        exchanges += result.attempt.code
      }
    }
  }

  // I8, against the policy of the launch the redirect answers.
  private fun issuerFailure(target: ModelFlow, iss: String?): String? {
    val launch = target.attempt
    return when {
      (iss == null || iss == "absent") && launch.issRequired -> AUTHENTICATION_ERROR
      iss == "mismatch" && launch.hasIssuer -> AUTHENTICATION_ERROR
      else -> null
    }
  }

  private fun redirectFailure(target: ModelFlow) =
    if (target.kind == FlowKind.Authorize) AUTHENTICATION_ERROR else END_SESSION_FAILED

  /** Settles [target]'s promise: rejected with [code], or resolved when [code] is null. */
  private fun settle(target: ModelFlow, code: String?) {
    target.state = FlowState.Settled
    if (code != null) target.probe.reject(code) else target.probe.resolve("result")
  }

  // The codes as test-fixtures/result-shapes.json names them, spelled out so a changed constant in
  // the production code does not change the model with it.
  companion object {
    const val SERVICE_CONFIGURATION_FETCH_ERROR = "service_configuration_fetch_error"
    const val IN_PROGRESS = "authentication_in_progress"
    const val USER_CANCELLED = "user_cancelled"
    const val FLOW_CANCELLED = "flow_cancelled"
    const val BROWSER_NOT_FOUND = "browser_not_found"
    const val AUTHENTICATION_ERROR = "authentication_error"
    const val AUTHENTICATION_FAILED = "authentication_failed"
    const val END_SESSION_FAILED = "end_session_failed"
  }
}
