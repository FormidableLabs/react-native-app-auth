package com.rnappauth.flow

/** States of an interactive flow, as named in test-fixtures/flow-sequences.json. */
enum class FlowState {
  Idle,
  Launching,
  AwaitingRedirect,
  Validating,
  Exchanging,
  Orphaned,
  Settled,
}

enum class FlowKind {
  Authorize,
  Logout,
}

/**
 * A promise rejection: [code] is the JS error code, [nativeError] the message of the native cause
 * that JS exposes as `error.nativeError`.
 */
class Failure(
  val code: String,
  val message: String?,
  val cause: Throwable? = null,
  val nativeError: String? = null,
)

/** How a flow ends: resolved with [Success.value] or rejected with [Failure]. */
sealed interface Settlement {
  class Success(val value: Any?) : Settlement

  class Rejected(val failure: Failure) : Settlement
}

/**
 * What the RFC 9207 issuer check expects. [required] is true when discovery advertised
 * `authorization_response_iss_parameter_supported`; [expectedIssuer] is the discovered issuer, or
 * the configured one when the app passed endpoints instead.
 */
data class IssuerPolicy(val expectedIssuer: String?, val required: Boolean) {
  companion object {
    val NONE = IssuerPolicy(expectedIssuer = null, required = false)
  }
}

/** An error the provider or the browser step reported. [code] is the OAuth error or a code of ours; null takes the flow's fallback code. */
class RedirectError(
  val code: String?,
  val message: String?,
  val cause: Throwable? = null,
  val nativeError: String? = null,
)

/** A result of the browser step, classified before it reaches the coordinator. */
sealed interface RedirectOutcome {
  /**
   * The provider redirected back. [error] is its error parameter, which wins over the state check.
   * [requestPolicy] is the issuer policy saved with the request, used when the flow was recovered.
   * [result] is the mapped result for skipCodeExchange and logout; [response] is the platform's
   * parsed response, which the code exchange uses.
   */
  class Redirect(
    val error: RedirectError?,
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
 * One delivery of a browser result. [token] is its identity (the Android result Intent): the same
 * delivery forwarded twice is the same token, and a consumed token is never handled again. A
 * delivery that is not [recoverable] (an activity result without data) is never kept for recovery.
 */
class Delivery(
  val token: Any,
  val kind: FlowKind,
  val outcome: RedirectOutcome,
  val recoverable: Boolean = true,
)

/** Why a flow could not open the browser. */
sealed interface LaunchFailure {
  class BrowserNotFound(val message: String?) : LaunchFailure

  class StartFailed(val message: String?, val cause: Throwable? = null) : LaunchFailure

  /** A failure with its own code, such as a discovery error before the launch. */
  class Rejected(val failure: Failure) : LaunchFailure
}

/** Work the coordinator asks its owner to do, outside the coordinator's lock. */
sealed interface FlowCommand<C> {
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
class Flow<C> internal constructor(
  val id: Long,
  val kind: FlowKind,
  val skipCodeExchange: Boolean,
  val recovered: Boolean,
  val context: C,
) {
  /** Set by the owner before the browser opens, once the configuration is known. */
  @Volatile var issuerPolicy: IssuerPolicy? = null

  internal var state: FlowState = FlowState.Launching

  override fun toString(): String = "Flow($id, $kind, $state)"
}

sealed interface StartResult<C> {
  /** [discardedOrphan]: a result kept for recovery was dropped because this flow started. */
  class Started<C>(
    val flow: Flow<C>,
    val commands: List<FlowCommand<C>>,
    val discardedOrphan: Boolean = false,
  ) : StartResult<C>

  class Rejected<C>(val failure: Failure) : StartResult<C>
}

sealed interface ResumeResult<C> {
  /** Nothing to claim, or a live flow owns the result: resolve `null` (I7). */
  class Nothing<C> : ResumeResult<C>

  class Claimed<C>(val flow: Flow<C>, val commands: List<FlowCommand<C>>) : ResumeResult<C>
}

class CancelResult<C>(val cancelled: Boolean, val commands: List<FlowCommand<C>>)
