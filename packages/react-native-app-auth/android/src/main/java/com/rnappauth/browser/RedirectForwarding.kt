package com.rnappauth.browser

/**
 * Whether RNAppAuthRedirectActivity forwards a redirect to RNAppAuthActivity. Forwarding brings
 * that activity to the top with CLEAR_TOP, which closes the browser above it, and the activity
 * settles the launch it holds with whatever URL it gets. So while a flow owns the browser step, only
 * a redirect that carries that launch's `state`, once, is forwarded; anything else, such as a late
 * redirect of a cancelled sign-in, is dropped and the flow keeps waiting. iOS resumes a session the
 * same way. With no such flow (the process died or JS reloaded while the browser was open) every
 * redirect is forwarded, so the result reaches the stash for `resumePendingAuthorize()`.
 */
internal object RedirectForwarding {
  /** [states]: the redirect's `state` query values. [awaitedState]: the owning launch's, if any. */
  fun forward(states: List<String>, awaitedState: String?): Boolean = awaitedState == null || states == listOf(awaitedState)
}
