package com.rnappauth

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.util.Log
import com.rnappauth.browser.BrowserResultSink
import com.rnappauth.browser.RedirectForwarding

/**
 * Receives the redirect on the Custom Tabs path: the library manifest gives it an intent filter for
 * `${appAuthRedirectScheme}`. It forwards the redirect to [RNAppAuthActivity] with CLEAR_TOP and
 * SINGLE_TOP, which also removes the Custom Tab above that activity, and finishes. AppAuth's
 * RedirectUriReceiverActivity, in this library's package; apps with several redirect schemes
 * re-declare it with `tools:node="replace"`. It is exported, so an intent without data, which is no
 * redirect, is not forwarded: it would read as a closed browser and cancel the flow.
 *
 * RNAppAuthActivity settles whatever launch it holds with the URL it gets, and the URL is all this
 * activity knows. So while a flow owns the browser step, a redirect to another path, or with
 * another `state` (a late one of an earlier sign-in, say), is dropped, and the flow and its browser
 * stay as they are. A redirect with no `state` to the launch's redirect URL goes on, and the flow
 * rejects it ([RedirectForwarding]). Before the launch's browser has opened, nothing goes on.
 */
public class RNAppAuthRedirectActivity : Activity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    intent.data?.let { redirect ->
      if (BrowserResultSink.process.forwardsRedirect(states(redirect), redirect.toString())) {
        startActivity(
          Intent(this, RNAppAuthActivity::class.java)
            .setData(redirect)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        )
      } else {
        Log.w(TAG, "Dropped a redirect that does not belong to the authorize or logout in progress")
      }
    }
    finish()
  }

  // An opaque URI (no `//` or `/` after the scheme) has no query to read.
  private fun states(redirect: Uri): List<String> =
    if (redirect.isOpaque) emptyList() else RedirectForwarding.states(redirect.encodedQuery)

  private companion object {
    const val TAG = "RNAppAuth"
  }
}
