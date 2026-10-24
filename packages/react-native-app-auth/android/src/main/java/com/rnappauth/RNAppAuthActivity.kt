package com.rnappauth

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.browser.auth.AuthTabIntent
import androidx.browser.customtabs.CustomTabsIntent
import androidx.browser.customtabs.TrustedWebUtils
import com.rnappauth.browser.AuthTabRedirect
import com.rnappauth.browser.AuthTabResults
import com.rnappauth.browser.BrowserLaunch
import com.rnappauth.browser.BrowserPath
import com.rnappauth.browser.BrowserResultSink
import com.rnappauth.flow.Delivery
import com.rnappauth.flow.FlowKind
import com.rnappauth.flow.LaunchFailure
import com.rnappauth.flow.RedirectOutcome
import java.lang.ref.WeakReference

/**
 * Owns one flow's browser step, as AppAuth's AuthorizationManagementActivity did: translucent, not
 * exported, `singleTask`. It opens the browser once, receives the redirect, and settles exactly once
 * through [BrowserResultSink], then finishes; finished before it settled, it settles on the way out
 * Its launch, whether it opened the browser and whether it settled are saved with its state, so
 * so after process death the recreated activity parses the redirect against the request that was
 * sent and delivers into the sink, whose stash keeps it for `resumePendingAuthorize()`.
 *
 * Two paths:
 * - Custom Tabs: the redirect comes back as a new intent from [RNAppAuthRedirectActivity]. Resuming
 *   after the browser opened without one means the person closed the tab.
 * - Auth Tab: the browser returns the redirect as an activity result to the launcher registered
 *   below. It is registered on every creation, before the activity starts, so a recreated activity
 *   receives the result too.
 *
 * Runs on the main thread. A new launch delivered to a lingering instance (it is `singleTask`)
 * replaces the old one, whose flow has settled already, since a new flow can only start then.
 */
class RNAppAuthActivity : ComponentActivity() {
  private val sink = BrowserResultSink.process
  private val authTab = AuthTabIntent.registerActivityResultLauncher(this, ::onAuthTabResult)

  private var launch: BrowserLaunch? = null
  private var started = false
  private var settled = false

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    if (savedInstanceState != null) {
      launch = BrowserLaunch.from(savedInstanceState.getBundle(KEY_LAUNCH))
      started = savedInstanceState.getBoolean(KEY_STARTED)
      settled = savedInstanceState.getBoolean(KEY_SETTLED)
    } else {
      launch = BrowserLaunch.from(intent.extras)
    }
    current = WeakReference(this)
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    setIntent(intent)
    BrowserLaunch.from(intent.extras)?.let { next ->
      launch = next
      started = false
      settled = false
    }
  }

  override fun onResume() {
    super.onResume()
    val launch = launch
    when {
      // cancel(): the module settled the flow already.
      intent.getBooleanExtra(EXTRA_CANCEL, false) -> finishSettled()
      // A redirect or cancel for nothing this activity started, or a flow it has settled.
      launch == null || settled -> finishSettled()
      intent.data != null -> settle(launch, launch.redirect(requireNotNull(intent.data)))
      !started -> open(launch)
      // The Custom Tab closed without a redirect.
      launch.path == BrowserPath.CustomTabs -> settle(launch, RedirectOutcome.UserCancelled("The browser was closed"))
      // Auth Tab: the launcher's callback settles.
      else -> Unit
    }
  }

  override fun onSaveInstanceState(outState: Bundle) {
    super.onSaveInstanceState(outState)
    launch?.let { outState.putBundle(KEY_LAUNCH, it.toBundle()) }
    outState.putBoolean(KEY_STARTED, started)
    outState.putBoolean(KEY_SETTLED, settled)
  }

  override fun onDestroy() {
    // An instance that goes away for good before it settled settles the launch it still owns,
    // so the flow never waits forever. A configuration change recreates it with its saved state.
    if (isFinishing && !isChangingConfigurations) settleAbandoned()
    if (current?.get() === this) current = null
    super.onDestroy()
  }

  private fun settleAbandoned() {
    val launch = launch
    if (launch == null || settled) return
    if (started) {
      deliver(launch, RedirectOutcome.UserCancelled("The browser step was closed before it finished"))
    } else {
      settled = true
      sink.presentFailed(launch.state, LaunchFailure.StartFailed("The browser step was closed before the browser opened"))
    }
  }

  private fun open(launch: BrowserLaunch) {
    if (!sink.shouldOpen(launch.state)) {
      // Cancelled before the browser opened, or the module is gone with its flow.
      finishSettled()
      return
    }
    started = true
    try {
      Log.i(TAG, "Opening ${launch.path} in ${launch.browserPackage}")
      when (launch.path) {
        BrowserPath.AuthTab -> openAuthTab(launch)
        BrowserPath.CustomTabs -> openCustomTab(launch)
      }
    } catch (error: ActivityNotFoundException) {
      launchFailed(launch, LaunchFailure.BrowserNotFound(error.message))
      return
    } catch (error: Exception) {
      // No exception of the browser step reaches the app: the flow rejects instead.
      launchFailed(launch, LaunchFailure.StartFailed(error.message, error))
      return
    }
    sink.presented(launch.state)
  }

  private fun openCustomTab(launch: BrowserLaunch) {
    val intent =
      if (launch.customTab) {
        val customTabs = CustomTabsIntent.Builder().setEphemeralBrowsingEnabled(launch.ephemeral).build()
        if (launch.trustedWebActivity) {
          customTabs.intent.putExtra(TrustedWebUtils.EXTRA_LAUNCH_AS_TRUSTED_WEB_ACTIVITY, true)
        }
        customTabs.intent
      } else {
        Intent(Intent.ACTION_VIEW)
      }
    intent.setPackage(launch.browserPackage)
    intent.data = launch.browserUri()
    startActivity(intent)
  }

  private fun openAuthTab(launch: BrowserLaunch) {
    val authTabIntent = AuthTabIntent.Builder().setEphemeralBrowsingEnabled(launch.ephemeral).build()
    authTabIntent.intent.setPackage(launch.browserPackage)
    when (val redirect = checkNotNull(launch.authTab) { "The Auth Tab launch has no redirect" }) {
      is AuthTabRedirect.Scheme -> authTabIntent.launch(authTab, launch.browserUri(), redirect.scheme)
      is AuthTabRedirect.Https -> authTabIntent.launch(authTab, launch.browserUri(), redirect.host, redirect.path)
    }
  }

  private fun onAuthTabResult(result: AuthTabIntent.AuthResult) {
    val launch = launch ?: return
    if (settled || intent.getBooleanExtra(EXTRA_CANCEL, false)) return
    val uri = result.resultUri
    settle(launch, AuthTabResults.outcome(result.resultCode, uri != null) { launch.redirect(requireNotNull(uri)) })
  }

  private fun launchFailed(launch: BrowserLaunch, failure: LaunchFailure) {
    settled = true
    sink.presentFailed(launch.state, failure)
    finish()
  }

  private fun settle(launch: BrowserLaunch, outcome: RedirectOutcome) {
    if (settled) return
    deliver(launch, outcome)
    finish()
  }

  private fun deliver(launch: BrowserLaunch, outcome: RedirectOutcome) {
    settled = true
    // One delivery object per settlement: its identity is what the stash and coordinator track.
    val recoverable = launch.kind == FlowKind.Authorize && outcome !is RedirectOutcome.UserCancelled
    sink.deliver(Delivery(Any(), launch.state, launch.kind, outcome, recoverable))
  }

  private fun finishSettled() {
    settled = true
    finish()
  }

  companion object {
    private const val TAG = "RNAppAuth"
    private const val EXTRA_CANCEL = "com.rnappauth.cancel"
    private const val KEY_LAUNCH = "com.rnappauth.launch"
    private const val KEY_STARTED = "com.rnappauth.started"
    private const val KEY_SETTLED = "com.rnappauth.settled"

    // The instance of this process, for cancel(); main thread only.
    private var current: WeakReference<RNAppAuthActivity>? = null

    internal fun launchIntent(context: Context, launch: BrowserLaunch): Intent =
      Intent(context, RNAppAuthActivity::class.java).putExtras(launch.toBundle())

    /**
     * Brings the activity back to the top with a cancel extra: CLEAR_TOP removes the browser above
     * it, and the activity finishes without delivering. Main thread.
     */
    internal fun closeBrowser() {
      val activity = current?.get() ?: return
      if (activity.isFinishing || activity.isDestroyed) return
      activity.startActivity(
        Intent(activity, RNAppAuthActivity::class.java)
          .putExtra(EXTRA_CANCEL, true)
          .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
      )
    }
  }
}
