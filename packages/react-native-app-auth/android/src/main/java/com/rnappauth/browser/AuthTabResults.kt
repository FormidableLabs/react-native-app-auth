package com.rnappauth.browser

import androidx.browser.auth.AuthTabIntent
import com.rnappauth.flow.RedirectError
import com.rnappauth.flow.RedirectOutcome

/** What an Auth Tab result means for the flow, by result code. */
internal object AuthTabResults {
  /**
   * [redirect] parses the result URI; it is only called for `RESULT_OK` with a URI. A verification
   * failure or any other code fails the flow with its own fallback code (`authentication_error` for
   * authorize); none of them is `browser_not_found`, because the browser did open.
   */
  fun outcome(resultCode: Int, hasResultUri: Boolean, redirect: () -> RedirectOutcome): RedirectOutcome =
    when (resultCode) {
      AuthTabIntent.RESULT_OK ->
        if (hasResultUri) redirect() else RedirectOutcome.Failed(RedirectError(null, "The Auth Tab returned no redirect"))
      AuthTabIntent.RESULT_CANCELED -> RedirectOutcome.UserCancelled("The Auth Tab was closed")
      AuthTabIntent.RESULT_VERIFICATION_FAILED ->
        RedirectOutcome.Failed(RedirectError(null, "The Auth Tab could not verify the redirect (RESULT_VERIFICATION_FAILED)"))
      AuthTabIntent.RESULT_VERIFICATION_TIMED_OUT ->
        RedirectOutcome.Failed(RedirectError(null, "The Auth Tab timed out verifying the redirect (RESULT_VERIFICATION_TIMED_OUT)"))
      else -> RedirectOutcome.Failed(RedirectError(null, "The Auth Tab returned an unknown result ($resultCode)"))
    }
}
