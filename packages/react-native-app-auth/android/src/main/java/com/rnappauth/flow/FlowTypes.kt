package com.rnappauth.flow

/** States of an interactive flow, as named in test-fixtures/flow-sequences.json. */
internal enum class FlowState {
  Idle,
  Launching,
  AwaitingRedirect,
  Validating,
  Exchanging,
  Orphaned,
  Settled,
}

internal enum class FlowKind {
  Authorize,
  Logout,
}

/**
 * A promise rejection: [code] is the JS error code, [nativeError] the message of the native cause
 * that JS exposes as `error.nativeError`.
 */
internal class Failure(
  val code: String,
  val message: String?,
  val cause: Throwable? = null,
  val nativeError: String? = null,
)

/** How a flow ends: resolved with [Success.value] or rejected with [Failure]. */
internal sealed interface Settlement {
  class Success(val value: Any?) : Settlement

  class Rejected(val failure: Failure) : Settlement
}

/**
 * What the RFC 9207 issuer check expects. [required] is true when discovery advertised
 * `authorization_response_iss_parameter_supported`; [expectedIssuer] is the discovered issuer. With
 * explicit endpoints there is no discovery and the policy is [NONE], so nothing is checked.
 */
internal data class IssuerPolicy(val expectedIssuer: String?, val required: Boolean) {
  companion object {
    val NONE = IssuerPolicy(expectedIssuer = null, required = false)
  }
}

/** An error the provider or the browser step reported. [code] is the OAuth error or a code of ours; null takes the flow's fallback code. */
internal class RedirectError(
  val code: String?,
  val message: String?,
  val cause: Throwable? = null,
  val nativeError: String? = null,
)

/** A result of the browser step, classified before it reaches the coordinator. */
internal sealed interface RedirectOutcome {
  /**
   * The provider redirected back. [error] is its error parameter, which counts only after the state
   * check and the issuer check.
   * [state] is the redirect's `state`; the live flow compares it with the state it sent (I4).
   * [stateMatches] says whether it matched the request the redirect was parsed against, which is
   * what a recovered flow, which sent nothing in this process, relies on. [requestPolicy] is the
   * issuer policy saved with the request, used when the flow was recovered. [result] is the mapped
   * result for skipCodeExchange and logout; [response] is the platform's parsed response, which the
   * code exchange uses.
   */
  class Redirect(
    val error: RedirectError?,
    val state: String?,
    val stateMatches: Boolean,
    val iss: String?,
    val requestPolicy: IssuerPolicy?,
    val result: Any?,
    val response: Any? = null,
  ) : RedirectOutcome

  /** The browser step failed without a redirect, for example an unknown result. */
  class Failed(val error: RedirectError) : RedirectOutcome

  /** The person closed the browser. */
  class UserCancelled(val message: String?) : RedirectOutcome
}

/**
 * One delivery of a browser result. [token] is its identity (one object per settlement of the
 * browser activity): the same delivery forwarded twice is the same token, and a consumed token is
 * never handled again. [launchState] is the `state` of the launch the result was produced for; a
 * live flow takes only a delivery addressed to its own launch. A delivery that is not
 * [recoverable] (a cancel, or any logout result) is never kept for recovery.
 */
internal class Delivery(
  val token: Any,
  val launchState: String?,
  val kind: FlowKind,
  val outcome: RedirectOutcome,
  val recoverable: Boolean = true,
)

/** Why a flow could not open the browser. */
internal sealed interface LaunchFailure {
  class BrowserNotFound(val message: String?) : LaunchFailure

  class StartFailed(val message: String?, val cause: Throwable? = null) : LaunchFailure

  /** A failure with its own code, such as a discovery error before the launch. */
  class Rejected(val failure: Failure) : LaunchFailure
}

/** Work the coordinator asks its owner to do, outside the coordinator's lock. */
internal sealed interface FlowCommand<C> {
  /** Resolve the configuration and open the browser for [flow]. */
  class Launch<C>(val flow: Flow<C>) : FlowCommand<C>

  /** Exchange the code in [delivery] with the options [flow] captured. */
  class Exchange<C>(val flow: Flow<C>, val delivery: Delivery) : FlowCommand<C>

  /** Settle [flow]'s promise. Emitted once per flow. */
  class Settle<C>(val flow: Flow<C>, val settlement: Settlement) : FlowCommand<C>
}

/**
 * One interactive flow. [context] is the owner's per-call data (its promise and the options it
 * captured at start); the coordinator never reads it.
 */
internal class Flow<C> internal constructor(
  val id: Long,
  val kind: FlowKind,
  val skipCodeExchange: Boolean,
  val context: C,
) {
  /** Set by the owner before the browser opens, once the configuration is known. */
  @Volatile var issuerPolicy: IssuerPolicy? = null

  /**
   * The `state` of the request this flow sent, set when its browser is about to open (I4). Browser
   * events name their flow by it, and a redirect must carry it. Null until then, and for a
   * recovered flow.
   */
  @Volatile var expectedState: String? = null
    internal set

  internal var state: FlowState = FlowState.Launching

  override fun toString(): String = "Flow($id, $kind, $state)"
}

internal sealed interface StartResult<C> {
  /** [discardedOrphan]: a result kept for recovery was dropped because this flow started. */
  class Started<C>(
    val flow: Flow<C>,
    val commands: List<FlowCommand<C>>,
    val discardedOrphan: Boolean = false,
  ) : StartResult<C>

  class Rejected<C>(val failure: Failure) : StartResult<C>
}

internal sealed interface ResumeResult<C> {
  /** Nothing to claim, or a live flow owns the result: resolve `null` (I7). */
  class Nothing<C> : ResumeResult<C>

  class Claimed<C>(val flow: Flow<C>, val commands: List<FlowCommand<C>>) : ResumeResult<C>
}

/** [state] is the `state` of the cancelled flow's launch, when it had one: the browser step to close. */
internal class CancelResult<C>(val cancelled: Boolean, val commands: List<FlowCommand<C>>, val state: String? = null)
