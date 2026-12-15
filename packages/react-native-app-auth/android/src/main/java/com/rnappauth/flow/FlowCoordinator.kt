package com.rnappauth.flow

import com.rnappauth.recovery.RecoveryStash

/**
 * The state machine for the interactive flows (authorize and logout), as specified by
 * test-fixtures/flow-sequences.json and its invariants I1–I8. Plain Kotlin with no Android or React
 * Native types, so the fixture runs against it as a JVM test.
 *
 * One flow at a time: authorize and logout share the slot (I3). Each event method takes the lock,
 * changes state, and returns the commands its owner must run after the lock is released. A
 * [FlowCommand.Settle] is emitted at most once per flow, which is what makes every promise settle
 * exactly once (I1) whatever order events arrive in.
 *
 * The coordinator shares [stash]'s lock: deciding whether a result has a live owner and stashing or
 * consuming it happen in one step, so a recovery claim and a live result can never both win (I2, I7).
 *
 * Thread safety: every public method may be called from any thread.
 */
internal class FlowCoordinator<C>(private val stash: RecoveryStash<Delivery>) {
  private var current: Flow<C>? = null
  private var nextId = 1L
  private var ignored = 0

  /** Events ignored because of the state they arrived in (I5). For tests and diagnostics. */
  val ignoredEvents: Int
    get() = synchronized(stash.lock) { ignored }

  val state: FlowState
    get() =
      synchronized(stash.lock) {
        val flow = current
        when {
          flow != null && flow.state != FlowState.Settled -> flow.state
          stash.hasPending -> FlowState.Orphaned
          flow != null -> FlowState.Settled
          else -> FlowState.Idle
        }
      }

  /**
   * Starts an interactive flow, or rejects with `authentication_in_progress` while another one is
   * live. A pending orphaned result is discarded: the app has moved on to a new flow. The result
   * says so, because it means the app started a flow before calling `resumePendingAuthorize()`.
   */
  fun start(kind: FlowKind, skipCodeExchange: Boolean, context: C): StartResult<C> =
    synchronized(stash.lock) {
      if (current?.isLive() == true) {
        return StartResult.Rejected(
          Failure(IN_PROGRESS, "Another authorization or logout is already in progress"),
        )
      }
      val orphan = stash.claim()
      val flow = Flow(nextId++, kind, skipCodeExchange && kind == FlowKind.Authorize, context)
      current = flow
      StartResult.Started(flow, listOf(FlowCommand.Launch(flow)), discardedOrphan = orphan != null)
    }

  /** Whether [flow] is still waiting for its browser to open. Checked right before the launch. */
  fun isLaunching(flow: Flow<C>): Boolean = synchronized(stash.lock) { flow === current && flow.state == FlowState.Launching }

  /**
   * Right before [flow]'s browser opens: records the `state` its request carries and says whether
   * the flow still wants the browser. A flow that was cancelled meanwhile keeps no state.
   */
  fun prepareLaunch(flow: Flow<C>, expectedState: String?): Boolean =
    synchronized(stash.lock) {
      if (flow !== current || flow.state != FlowState.Launching) return false
      flow.expectedState = expectedState
      true
    }

  /** Whether the flow whose request carries [expectedState] is still waiting for its browser. */
  fun isLaunching(expectedState: String): Boolean = synchronized(stash.lock) { launchingFlow(expectedState) != null }

  /**
   * The `state` of the launch that owns the browser step now: the live flow is opening its browser
   * or waiting for its redirect. Null when no flow owns it, as after process death or a JS reload.
   */
  fun awaitedRedirectState(): String? = browserStepOwner()?.flow?.expectedState

  /**
   * The flow that owns the browser step and whether its browser shows, read together. A flow that
   * is still opening its browser owns the step too: no redirect is its own yet, but none may go to
   * the stash either, which is only for a browser step with no live owner.
   */
  fun browserStepOwner(): BrowserStepOwner<C>? =
    synchronized(stash.lock) {
      current
        ?.takeIf { (it.state == FlowState.Launching || it.state == FlowState.AwaitingRedirect) && it.expectedState != null }
        ?.let { BrowserStepOwner(it, it.state == FlowState.AwaitingRedirect) }
    }

  /** The browser of the flow whose request carries [expectedState] is now showing. */
  fun presented(expectedState: String): List<FlowCommand<C>> =
    synchronized(stash.lock) {
      val flow = launchingFlow(expectedState)
      if (flow == null) {
        ignored++
        return emptyList()
      }
      presented(flow)
    }

  /** The browser of the flow whose request carries [expectedState] could not be opened. */
  fun launchFailed(expectedState: String, failure: LaunchFailure): List<FlowCommand<C>> =
    synchronized(stash.lock) {
      val flow = launchingFlow(expectedState)
      if (flow == null) {
        ignored++
        return emptyList()
      }
      launchFailed(flow, failure)
    }

  /** The browser for [flow] is now showing. */
  fun presented(flow: Flow<C>): List<FlowCommand<C>> =
    synchronized(stash.lock) {
      if (flow !== current || flow.state != FlowState.Launching) {
        ignored++
        return emptyList()
      }
      flow.state = FlowState.AwaitingRedirect
      emptyList()
    }

  /** [flow] could not open its browser (or could not get as far as trying). */
  fun launchFailed(flow: Flow<C>, failure: LaunchFailure): List<FlowCommand<C>> =
    synchronized(stash.lock) {
      if (flow !== current || flow.state != FlowState.Launching) {
        ignored++
        return emptyList()
      }
      val rejection =
        when (failure) {
          is LaunchFailure.BrowserNotFound -> Failure(BROWSER_NOT_FOUND, failure.message)
          is LaunchFailure.StartFailed -> Failure(flow.launchFailureCode(), failure.message, failure.cause)
          is LaunchFailure.Rejected -> failure.failure
        }
      settle(flow, Settlement.Rejected(rejection))
    }

  /**
   * A browser result arrived. The live flow waiting for it takes it if it was produced for that
   * flow's launch; a result for nobody, in a process where no flow ever started (the process died
   * during the browser step), is kept for [resume]; anything else is ignored and consumed.
   */
  fun deliver(delivery: Delivery): List<FlowCommand<C>> =
    synchronized(stash.lock) {
      if (stash.isConsumed(delivery.token)) {
        ignored++
        return emptyList()
      }
      val flow = current
      when {
        flow == null && delivery.kind == FlowKind.Authorize && delivery.recoverable -> {
          stash.offer(delivery)
          emptyList()
        }
        flow != null && flow.state == FlowState.AwaitingRedirect && flow.kind == delivery.kind && flow.addressedBy(delivery) -> {
          stash.consume(delivery.token)
          validate(flow, delivery)
        }
        else -> {
          // A duplicate, a late result, one for an earlier launch, or one for the other flow kind.
          // Consuming it also removes the copy the sink stashed, so it cannot be claimed later.
          ignored++
          stash.consume(delivery.token)
          emptyList()
        }
      }
    }

  /** The code exchange that [flow] started finished. */
  fun exchangeFinished(flow: Flow<C>, settlement: Settlement): List<FlowCommand<C>> =
    synchronized(stash.lock) {
      if (flow !== current || flow.state != FlowState.Exchanging) {
        ignored++
        return emptyList()
      }
      settle(flow, settlement)
    }

  /**
   * Programmatic cancel. Settles a flow that is launching or waiting for its redirect with
   * `flow_cancelled`; a redirect that follows is ignored (I8). A flow that is exchanging its code is
   * left to finish, because the code has already been sent.
   */
  fun cancel(): CancelResult<C> =
    synchronized(stash.lock) {
      val flow = current
      if (flow == null || (flow.state != FlowState.Launching && flow.state != FlowState.AwaitingRedirect)) {
        ignored++
        return CancelResult(false, emptyList())
      }
      val state = flow.expectedState
      CancelResult(true, settle(flow, Settlement.Rejected(Failure(FLOW_CANCELLED, "The flow was cancelled"))), state)
    }

  /**
   * `resumePendingAuthorize()`: claims a stashed result once and completes it as an authorize flow
   * with [context]'s options. Returns [ResumeResult.Nothing] when nothing is stashed or a live flow
   * exists, so a live flow's result is never stolen (I7).
   */
  fun resume(skipCodeExchange: Boolean, context: C): ResumeResult<C> =
    synchronized(stash.lock) {
      if (current?.isLive() == true) {
        return ResumeResult.Nothing()
      }
      val delivery = stash.claim() ?: return ResumeResult.Nothing()
      val flow = Flow(nextId++, FlowKind.Authorize, skipCodeExchange, context)
      current = flow
      ResumeResult.Claimed(flow, validate(flow, delivery))
    }

  private fun validate(flow: Flow<C>, delivery: Delivery): List<FlowCommand<C>> {
    flow.state = FlowState.Validating
    val failure: Failure? =
      when (val outcome = delivery.outcome) {
        is RedirectOutcome.UserCancelled -> Failure(USER_CANCELLED, outcome.message)
        is RedirectOutcome.Failed -> outcome.error.toFailure(flow)
        // I4 against the request this flow sent, then the issuer (RFC 9207 section 2.4): a provider
        // error counts only from a response that passed both.
        is RedirectOutcome.Redirect ->
          when {
            !flow.accepts(outcome) ->
              Failure(flow.redirectFailureCode(), "The state in the response does not match the request")
            else ->
              (if (flow.kind == FlowKind.Authorize) issuerFailure(flow, outcome) else null)
                ?: outcome.error?.toFailure(flow)
          }
      }
    if (failure != null) {
      return settle(flow, Settlement.Rejected(failure))
    }
    val outcome = delivery.outcome as RedirectOutcome.Redirect
    if (flow.kind == FlowKind.Logout || flow.skipCodeExchange) {
      return settle(flow, Settlement.Success(outcome.result))
    }
    flow.state = FlowState.Exchanging
    return listOf(FlowCommand.Exchange(flow, delivery))
  }

  // RFC 9207: a required iss must be present, and a present iss must name the expected issuer.
  private fun issuerFailure(flow: Flow<C>, redirect: RedirectOutcome.Redirect): Failure? {
    val policy = flow.issuerPolicy ?: redirect.requestPolicy ?: IssuerPolicy.NONE
    val iss = redirect.iss
    return when {
      iss == null && policy.required ->
        Failure(AUTHENTICATION_ERROR, "The authorization response has no iss parameter, which the issuer requires")
      iss != null && policy.expectedIssuer != null && iss != policy.expectedIssuer ->
        Failure(AUTHENTICATION_ERROR, "The authorization response came from a different issuer")
      else -> null
    }
  }

  // I4 against the request this flow sent; a recovered flow sent nothing in this process, so it
  // relies on the comparison made against the saved request the redirect was parsed with.
  private fun Flow<C>.accepts(redirect: RedirectOutcome.Redirect): Boolean {
    val expected = expectedState ?: return redirect.stateMatches
    return redirect.state == expected
  }

  // A live flow takes only a result of its own launch, so a cancel or redirect that an earlier
  // launch's browser settles late cannot settle it. A recovered flow launched nothing in this process.
  private fun Flow<C>.addressedBy(delivery: Delivery): Boolean {
    val expected = expectedState ?: return true
    return delivery.launchState == expected
  }

  private fun launchingFlow(expectedState: String): Flow<C>? =
    current?.takeIf { it.state == FlowState.Launching && it.expectedState == expectedState }

  private fun settle(flow: Flow<C>, settlement: Settlement): List<FlowCommand<C>> {
    flow.state = FlowState.Settled
    return listOf(FlowCommand.Settle(flow, settlement))
  }

  private fun Flow<C>.isLive(): Boolean = state != FlowState.Settled

  private fun Flow<C>.redirectFailureCode(): String =
    if (kind == FlowKind.Authorize) AUTHENTICATION_ERROR else END_SESSION_FAILED

  private fun Flow<C>.launchFailureCode(): String =
    if (kind == FlowKind.Authorize) AUTHENTICATION_FAILED else END_SESSION_FAILED

  private fun RedirectError.toFailure(flow: Flow<C>): Failure =
    Failure(code ?: flow.redirectFailureCode(), message ?: code, cause, nativeError)

  companion object {
    const val IN_PROGRESS = "authentication_in_progress"
    const val USER_CANCELLED = "user_cancelled"
    const val FLOW_CANCELLED = "flow_cancelled"
    const val BROWSER_NOT_FOUND = "browser_not_found"
    const val AUTHENTICATION_ERROR = "authentication_error"
    const val AUTHENTICATION_FAILED = "authentication_failed"
    const val END_SESSION_FAILED = "end_session_failed"
  }
}

/** See [FlowCoordinator.browserStepOwner]. */
internal data class BrowserStepOwner<C>(val flow: Flow<C>, val browserOpen: Boolean)
