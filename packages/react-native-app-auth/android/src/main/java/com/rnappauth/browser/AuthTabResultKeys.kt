package com.rnappauth.browser

/**
 * The result key of each Auth Tab launch. An Auth Tab result names no flow: only the key its launcher
 * was registered under tells which launch it is for. Each launch gets a key of its own from a counter,
 * so a tab that closes late, after a newer launch replaced its own, reports under its old key and is
 * dropped, whether it arrives before or after the newer launch's intent, and even when the app passed
 * the same `state` twice. The counter and the current key are saved with the activity, so a recreated
 * activity registers the current key again and receives its result.
 */
internal class AuthTabResultKeys(sequence: Int = 0, current: String? = null) {
  /** How many keys this activity has handed out; saved with it. */
  var sequence: Int = sequence
    private set

  /** The key of the launch whose Auth Tab result is wanted; null when none is. */
  var current: String? = current
    private set

  /** A key for a new launch's Auth Tab, which becomes the current one. */
  fun next(state: String): String = "$PREFIX${++sequence}:$state".also { current = it }

  /** Whether a result under [key] is for the current launch. */
  fun accepts(key: String): Boolean = key == current

  /** The current launch settled or was replaced: no result is wanted any more. */
  fun release() {
    current = null
  }

  private companion object {
    const val PREFIX = "com.rnappauth.authTab:"
  }
}
