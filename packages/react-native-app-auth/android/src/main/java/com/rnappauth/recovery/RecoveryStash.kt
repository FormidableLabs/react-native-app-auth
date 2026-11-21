package com.rnappauth.recovery

import java.lang.ref.WeakReference

/**
 * The process-wide, claim-once holder for an authorization result that arrived with no live flow to
 * take it, which happens when the process died or JS reloaded while the browser was open.
 * [BrowserResultSink][com.rnappauth.browser.BrowserResultSink] offers every browser result here
 * before the live module sees it.
 *
 * Rules (invariants I2 and I7 in test-fixtures/flow-sequences.json):
 * - [claim] hands the pending item out once and marks it consumed.
 * - A consumed item is never accepted again, so a result delivered twice cannot be replayed.
 *   Consumed items are held weakly: the stash never keeps a code or verifier alive.
 *
 * [lock] guards this object. The flow coordinator holds it while it decides who owns a result, so
 * ownership and the stash change together.
 */
internal class RecoveryStash<T : Any>(private val identity: (T) -> Any) {
  val lock = Any()

  private var pending: T? = null
  private val consumed = ArrayDeque<WeakReference<Any>>()

  val hasPending: Boolean
    get() = synchronized(lock) { pending != null }

  /** Keeps [item] for a later [claim], unless it was consumed already. Replaces an older item. */
  fun offer(item: T) {
    synchronized(lock) {
      if (!isConsumed(identity(item))) {
        pending = item
      }
    }
  }

  /** Takes the pending item, if any, and marks it consumed. */
  fun claim(): T? =
    synchronized(lock) {
      val item = pending ?: return null
      pending = null
      markConsumed(identity(item))
      item
    }

  /** Marks [token] consumed and removes it if it is the pending item. */
  fun consume(token: Any) {
    synchronized(lock) {
      val item = pending
      if (item != null && identity(item) === token) {
        pending = null
      }
      markConsumed(token)
    }
  }

  fun isConsumed(token: Any): Boolean =
    synchronized(lock) { consumed.any { it.get() === token } }

  /** Forgets the pending item and every consumed one. Only tests call it; production never resets. */
  fun clear() {
    synchronized(lock) {
      pending = null
      consumed.clear()
    }
  }

  private fun markConsumed(token: Any) {
    consumed.removeAll { it.get() == null || it.get() === token }
    consumed.addLast(WeakReference(token))
    while (consumed.size > MAX_CONSUMED) {
      consumed.removeFirst()
    }
  }

  private companion object {
    // Results arrive one at a time; a few are enough to recognise a repeated delivery.
    const val MAX_CONSUMED = 8
  }
}
