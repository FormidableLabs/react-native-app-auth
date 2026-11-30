package com.rnappauth.browser

import android.util.Log
import com.rnappauth.core.AppAuthCore
import com.rnappauth.flow.Delivery
import com.rnappauth.flow.FlowKind
import com.rnappauth.flow.LaunchFailure
import com.rnappauth.recovery.RecoveryStash

/**
 * The only way browser results reach the module. [RNAppAuthActivity][com.rnappauth.RNAppAuthActivity]
 * reports here; the module that is alive, if any, listens.
 *
 * A result is offered to the process-wide [stash] first and then handed to the live listener, which
 * takes what its flow is waiting for (and so removes it from the stash), ignores late and duplicate
 * results, and leaves a result for no flow of its own in the stash for `resumePendingAuthorize()`.
 * Both steps run under the stash's lock, so `resumePendingAuthorize()` never sees a result that is
 * stashed but not yet decided, such as the redirect of a sign-in that `cancel()` already settled.
 * With no listener (a recreated activity in a new process, or after a JS reload) an authorize result
 * stays stashed; a logout result is dropped with a warning, since JS has no way to claim one.
 *
 * Browser events name their flow by the `state` of its request. The activity calls in on the main
 * thread; the listener is set and cleared by the module.
 */
internal class BrowserResultSink(
  val stash: RecoveryStash<Delivery>,
  private val warn: (String) -> Unit,
) {
  /** What the live module does with browser events. */
  interface Listener {
    fun shouldOpen(state: String): Boolean

    /** The launch that owns the browser step, or null when no flow owns it. */
    fun awaitedRedirect(): AwaitedRedirect?

    /** The browser step of the launch with [state] opened, on [path]. */
    fun presented(state: String, path: BrowserPath)

    fun presentFailed(state: String, failure: LaunchFailure)

    /**
     * Decides who owns [delivery]. The sink holds the stash's lock during the call; the returned
     * work (settling promises, starting an exchange) runs after it is released.
     */
    fun accept(delivery: Delivery): () -> Unit
  }

  @Volatile private var listener: Listener? = null

  // Synchronized with stopListening, so the old module's stop cannot interleave with the new
  // module's listen and clear the new listener.
  @Synchronized
  fun listen(listener: Listener) {
    this.listener = listener
  }

  /** Clears [listener] unless a newer module has replaced it already. */
  @Synchronized
  fun stopListening(listener: Listener) {
    if (this.listener === listener) this.listener = null
  }

  /** Whether the flow still wants its browser. With no module there is nobody to report to. */
  fun shouldOpen(state: String): Boolean = listener?.shouldOpen(state) ?: false

  /**
   * Whether the [redirect] URL, which carries the `state` values [states], goes on to
   * RNAppAuthActivity. With no module there is no flow to protect, so it goes on and the stash keeps
   * the result.
   */
  fun forwardsRedirect(states: List<String>, redirect: String): Boolean =
    RedirectForwarding.forward(states, redirect, listener?.awaitedRedirect())

  fun presented(state: String, path: BrowserPath) {
    listener?.presented(state, path)
  }

  fun presentFailed(state: String, failure: LaunchFailure) {
    listener?.presentFailed(state, failure)
  }

  fun deliver(delivery: Delivery) {
    val work =
      synchronized(stash.lock) {
        if (delivery.recoverable) stash.offer(delivery)
        listener?.accept(delivery)
      }
    when {
      work != null -> work()
      delivery.kind == FlowKind.Logout -> warn(AppAuthCore.DROPPED_LOGOUT_WARNING)
    }
  }

  companion object {
    /** The sink of this process. Results that arrive before or without a module wait in its stash. */
    val process = BrowserResultSink(RecoveryStash { it.token }) { message -> Log.w("RNAppAuth", message) }
  }
}
