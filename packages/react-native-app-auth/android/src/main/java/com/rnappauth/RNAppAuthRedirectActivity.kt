package com.rnappauth

import android.app.Activity
import android.content.Intent
import android.os.Bundle

/**
 * Receives the redirect on the Custom Tabs path: the library manifest gives it an intent filter for
 * `${appAuthRedirectScheme}`. It forwards the redirect to [RNAppAuthActivity] with CLEAR_TOP and
 * SINGLE_TOP, which also removes the Custom Tab above that activity, and finishes. AppAuth's
 * RedirectUriReceiverActivity, in this library's package; apps with several redirect schemes
 * re-declare it with `tools:node="replace"`.
 */
class RNAppAuthRedirectActivity : Activity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    startActivity(
      Intent(this, RNAppAuthActivity::class.java)
        .setData(intent.data)
        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
    )
    finish()
  }
}
