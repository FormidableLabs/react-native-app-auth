package com.rnappauth.flow

import com.rnappauth.recovery.RecoveryStash

/** Records how a promise settled. Settling twice is recorded, not prevented: I1 is checked on it. */
internal class Probe(val label: String) {
  var settlements = 0
    private set
  var value: Any? = null
    private set
  var code: String? = null
    private set

  fun resolve(result: Any?) {
    settlements++
    value = result
  }

  fun reject(errorCode: String) {
    settlements++
    code = errorCode
  }

  fun settle(settlement: Settlement) {
    when (settlement) {
      is Settlement.Success -> resolve(settlement.value)
      is Settlement.Rejected -> reject(settlement.failure.code)
    }
  }

  /** `pending`, `null`, `result` or `error:<code>`, as the fixture's resume outcomes are written. */
  val outcome: String
    get() =
      when {
        settlements == 0 -> "pending"
        code != null -> "error:$code"
        value == null -> "null"
        else -> "result"
      }

  override fun toString(): String = "$label($outcome, $settlements)"
}

/**
 * Per-call options a flow captures at start: headers, timeout, insecure mode, client secret and
 * client authentication. Each call gets distinct values, so a mix-up shows (I6).
 */
internal data class CallOptions(
  val headers: Map<String, String>,
  val timeoutSeconds: Double,
  val insecure: Boolean,
  val clientSecret: String?,
  val clientAuthMethod: String,
) {
  companion object {
    fun forCall(call: Int, insecure: Boolean = false, authMethod: String = "basic") =
      CallOptions(
        headers = mapOf("X-Call" to "call-$call"),
        timeoutSeconds = call.toDouble(),
        insecure = insecure,
        clientSecret = "secret-$call",
        clientAuthMethod = authMethod,
      )
  }
}

/** Stands in for a delivery's identity: a fresh object per settlement, carrying its code. */
internal class FakeIntent(val code: String, private val serial: Int) {
  override fun toString(): String = "FakeIntent($code#$serial)"
}

/**
 * One token exchange the system under test ran, with the options it used and the ones expected: those
 * of the launch its delivery is addressed to, or of the resume call that claimed it after process
 * death. Null when the harness knows neither.
 */
internal class ExchangeRecord(val code: String, val used: CallOptions, val expected: CallOptions?)

/** How a start's discovery goes: [pending] holds it until `discovered`, [fails] makes it fail. */
internal data class DiscoveryPlan(val pending: Boolean = false, val fails: Boolean = false)

/**
 * The system under test as the fixture runner drives it. Two bindings exist: the bare coordinator
 * with fake command sinks ([CoordinatorHarness]) and the module core with a fake platform.
 */
internal interface FlowHarness {
  /** The current process's stash. The browser result sink offers recoverable results to it first. */
  val stash: RecoveryStash<Delivery>
  val state: FlowState
  val ignored: Int
  val exchanges: List<ExchangeRecord>
  val hasPendingExchange: Boolean

  fun start(kind: FlowKind, skipCodeExchange: Boolean, policy: IssuerPolicy, options: CallOptions, probe: Probe, discovery: DiscoveryPlan)

  /** The oldest discovery that a start held finishes, with the result its plan named. */
  fun discovered()

  /**
   * The browser of the last launch opened, for a request whose `state` is [state]. Returns false
   * when no browser launch was ever requested in this process.
   */
  fun presented(state: String): Boolean

  fun presentFailed(failure: LaunchFailure): Boolean

  /** The live module's listener on the browser result sink. */
  fun deliver(delivery: Delivery)

  /** What the live module tells RNAppAuthRedirectActivity: the `state` a forwarded redirect must carry. */
  fun awaitedRedirectState(): String?

  fun cancel(): Boolean

  fun finishExchange(settlement: Settlement)

  fun resume(skipCodeExchange: Boolean, options: CallOptions, probe: Probe)

  fun concurrentRefresh(options: CallOptions, probe: Probe)

  /** Everything in memory is gone: a new stash and a new coordinator. */
  fun processDeath()

  /** A JS reload: a new module with a new coordinator, in the same process with the same stash. */
  fun reload()
}

/** The coordinator alone; its commands go to fake sinks that record launches and exchanges. */
internal class CoordinatorHarness : FlowHarness {
  class Call(val probe: Probe, val options: CallOptions, val expected: CallOptions)

  override var stash = RecoveryStash<Delivery> { it.token }
    private set
  private var coordinator = FlowCoordinator<Call>(stash)
  private var ignoredBefore = 0
  private var pendingLaunch: Flow<Call>? = null
  private val heldDiscoveries = ArrayDeque<Pair<Flow<Call>, Boolean>>()
  private var pendingExchange: FlowCommand.Exchange<Call>? = null
  private val launchOptions = mutableMapOf<String, CallOptions>()
  private var resumedOptions: CallOptions? = null
  override val exchanges = mutableListOf<ExchangeRecord>()

  override val state: FlowState get() = coordinator.state
  override val ignored: Int get() = ignoredBefore + coordinator.ignoredEvents
  override val hasPendingExchange: Boolean get() = pendingExchange != null

  override fun start(
    kind: FlowKind,
    skipCodeExchange: Boolean,
    policy: IssuerPolicy,
    options: CallOptions,
    probe: Probe,
    discovery: DiscoveryPlan,
  ) {
    // The call keeps its own copy, as the module parses each request into a new object.
    when (val result = coordinator.start(kind, skipCodeExchange, Call(probe, options.copy(), options))) {
      is StartResult.Rejected -> probe.reject(result.failure.code)
      is StartResult.Started -> {
        result.flow.issuerPolicy = policy
        // As the module does: the launch waits for discovery, which may fail instead.
        when {
          discovery.pending -> heldDiscoveries.addLast(result.flow to discovery.fails)
          discovery.fails -> run(coordinator.launchFailed(result.flow, discoveryFailure()))
          else -> run(result.commands)
        }
      }
    }
  }

  override fun discovered() {
    val (flow, fails) = heldDiscoveries.removeFirst()
    if (fails) {
      run(coordinator.launchFailed(flow, discoveryFailure()))
    } else if (coordinator.isLaunching(flow)) {
      pendingLaunch = flow
    }
  }

  override fun presented(state: String): Boolean {
    val flow = pendingLaunch ?: return false
    coordinator.prepareLaunch(flow, state)
    launchOptions[state] = flow.context.expected
    run(coordinator.presented(state))
    return true
  }

  override fun presentFailed(failure: LaunchFailure): Boolean {
    val flow = pendingLaunch ?: return false
    run(coordinator.launchFailed(flow, failure))
    return true
  }

  override fun deliver(delivery: Delivery) = run(coordinator.deliver(delivery))

  override fun awaitedRedirectState(): String? = coordinator.awaitedRedirectState()

  override fun cancel(): Boolean {
    val result = coordinator.cancel()
    run(result.commands)
    return result.cancelled
  }

  override fun finishExchange(settlement: Settlement) {
    val exchange = checkNotNull(pendingExchange) { "No exchange in flight" }
    pendingExchange = null
    run(coordinator.exchangeFinished(exchange.flow, settlement))
  }

  override fun resume(skipCodeExchange: Boolean, options: CallOptions, probe: Probe) {
    resumedOptions = options
    when (val result = coordinator.resume(skipCodeExchange, Call(probe, options.copy(), options))) {
      is ResumeResult.Nothing -> probe.resolve(null)
      is ResumeResult.Claimed -> run(result.commands)
    }
  }

  // A refresh never touches the coordinator; at this level there is nothing it could change.
  override fun concurrentRefresh(options: CallOptions, probe: Probe) = probe.resolve("refreshed")

  override fun processDeath() {
    stash = RecoveryStash { it.token }
    reload()
  }

  override fun reload() {
    ignoredBefore += coordinator.ignoredEvents
    coordinator = FlowCoordinator(stash)
    pendingLaunch = null
    pendingExchange = null
    heldDiscoveries.clear()
    launchOptions.clear()
  }

  private fun run(commands: List<FlowCommand<Call>>) {
    for (command in commands) {
      when (command) {
        is FlowCommand.Launch -> pendingLaunch = command.flow
        is FlowCommand.Exchange -> {
          val expected = command.delivery.launchState?.let(launchOptions::get) ?: resumedOptions
          exchanges += ExchangeRecord((command.delivery.token as FakeIntent).code, command.flow.context.options, expected)
          pendingExchange = command
        }
        is FlowCommand.Settle -> command.flow.context.probe.settle(command.settlement)
      }
    }
  }
}

/** The rejection a failed discovery gives the flow waiting for it. */
internal fun discoveryFailure(): LaunchFailure.Rejected =
  LaunchFailure.Rejected(Failure("service_configuration_fetch_error", "Failed to fetch configuration"))
