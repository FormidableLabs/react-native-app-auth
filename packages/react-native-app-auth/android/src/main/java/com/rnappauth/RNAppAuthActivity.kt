package com.rnappauth

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.browser.auth.AuthTabIntent
import androidx.browser.customtabs.CustomTabsIntent
import androidx.browser.customtabs.CustomTabsSession
import androidx.browser.customtabs.TrustedWebUtils
import com.rnappauth.browser.AuthTabRedirect
import com.rnappauth.browser.AuthTabResultKeys
import com.rnappauth.browser.AuthTabResults
import com.rnappauth.browser.BrowserLaunch
import com.rnappauth.browser.BrowserPath
import com.rnappauth.browser.BrowserResultSink
import com.rnappauth.browser.CustomTabsSessionBinding
import com.rnappauth.browser.WarmSession
import com.rnappauth.flow.Delivery
import com.rnappauth.flow.FlowKind
import com.rnappauth.flow.LaunchFailure
import com.rnappauth.flow.RedirectOutcome
import java.lang.ref.WeakReference

/**
 * Owns one flow's browser step, as AppAuth's AuthorizationManagementActivity did: translucent, not
 * exported, `singleTask`. It opens the browser once, receives the redirect, and settles exactly once
 * through [BrowserResultSink], then finishes; finished before it settled, it settles on the way out.
 * Its launch, whether it opened the browser and whether it settled are saved with its state, so
 * after process death the recreated activity parses the redirect against the request that was
 * sent and delivers into the sink, whose stash keeps it for `resumePendingAuthorize()`.
 *
 * Two paths:
 * - Custom Tabs: the redirect comes back as a new intent from [RNAppAuthRedirectActivity]. Resuming
 *   after the browser opened without one means the person closed the tab. A Trusted Web Activity
 *   launch first binds the browser's Custom Tabs service and opens with its session.
 * - Auth Tab: the browser returns the redirect as an activity result. Each launch registers its own
 *   launcher, under a key of its own ([AuthTabResultKeys]), and unregisters it once it settles or is
 *   replaced. The key is saved with the activity and registered again on creation, before the
 *   activity starts, so a recreated activity receives the result too. The result is applied in
 *   onResume, once every intent of the same return has arrived: a redirect that came as a new intent
 *   wins over the result of the tab it cleared.
 *
 * Runs on the main thread. A new launch delivered to a lingering instance (it is `singleTask`)
 * replaces the old one, whose flow has settled already, since a new flow can only start then; one
 * that reaches an instance already finishing is sent on to a fresh instance. Everything that arrives
 * later for the old launch is ignored: `cancel()`'s close, addressed by its `state`, and the result of
 * its Auth Tab, which arrives under the old launch's key, before or after the new launch's intent.
 */
public class RNAppAuthActivity : ComponentActivity() {
  private val sink = BrowserResultSink.process

  private var launch: BrowserLaunch? = null

  // Whether the launch's browser has opened. A Trusted Web Activity launch that still waits for its
  // session has opened none: ended now, it fails to start instead of reporting a closed browser.
  private var started = false
  private var settled = false

  // The result key of the launch whose Auth Tab is outstanding, its launcher, and that tab's result
  // until onResume.
  private var authTabKeys = AuthTabResultKeys()
  private var authTabLauncher: ActivityResultLauncher<Intent>? = null
  private var authTabOutcome: RedirectOutcome? = null

  // A Trusted Web Activity launch: the browser's Custom Tabs session, bound until this goes away.
  private var sessionBinding: CustomTabsSessionBinding? = null

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    if (savedInstanceState != null) {
      launch = BrowserLaunch.from(savedInstanceState.getBundle(KEY_LAUNCH))
      started = savedInstanceState.getBoolean(KEY_STARTED)
      settled = savedInstanceState.getBoolean(KEY_SETTLED)
      authTabKeys = AuthTabResultKeys(savedInstanceState.getInt(KEY_AUTH_TAB_SEQUENCE), savedInstanceState.getString(KEY_AUTH_TAB))
      // The registry restored its launched keys in super.onCreate: a result for this key waits there.
      authTabKeys.current?.let(::registerAuthTab)
    } else {
      launch = BrowserLaunch.from(intent.extras)
    }
    current = WeakReference(this)
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    val next = BrowserLaunch.from(intent.extras)
    when {
      // This instance is on its way out for the old launch: a fresh instance opens the new one.
      next != null && isFinishing -> startActivity(launchIntent(this, next))
      next != null -> {
        setIntent(intent)
        launch = next
        started = false
        settled = false
        releaseAuthTab()
        releaseSession()
        authTabOutcome = null
      }
      // cancel(): the module settled the flow already. A close for an older launch is ignored.
      intent.hasExtra(EXTRA_CANCEL) -> if (launch?.state == intent.getStringExtra(EXTRA_CANCEL)) settled = true
      else -> setIntent(intent)
    }
  }

  override fun onResume() {
    super.onResume()
    val launch = launch
    // A redirect that arrives before this launch's browser opened is not its own: its `state` is not
    // out yet. Settling on it would finish this activity while the flow waits for its browser.
    if (!started && intent.data != null) intent.data = null
    when {
      // A redirect for nothing this activity started, or a flow it has settled.
      launch == null || settled -> finishSettled()
      intent.data != null -> settle(launch, redirectOutcome(launch, requireNotNull(intent.data)))
      authTabOutcome != null -> settle(launch, requireNotNull(authTabOutcome))
      // A Trusted Web Activity launch still waits for its session; the browser has not opened.
      sessionBinding?.waiting == true -> Unit
      !started -> open(launch)
      // The Custom Tab closed without a redirect.
      launch.path == BrowserPath.CustomTabs -> settle(launch, RedirectOutcome.UserCancelled("The browser was closed"))
      // Auth Tab: its result comes with the return from the tab.
      else -> Unit
    }
  }

  override fun onSaveInstanceState(outState: Bundle) {
    super.onSaveInstanceState(outState)
    launch?.let { outState.putBundle(KEY_LAUNCH, it.toBundle()) }
    // A Trusted Web Activity launch still waiting for its session saves false: the binding goes with
    // this instance, and the new one binds again and opens the browser.
    outState.putBoolean(KEY_STARTED, started)
    outState.putBoolean(KEY_SETTLED, settled)
    outState.putInt(KEY_AUTH_TAB_SEQUENCE, authTabKeys.sequence)
    outState.putString(KEY_AUTH_TAB, authTabKeys.current)
  }

  override fun onDestroy() {
    // An instance that goes away for good before it settled settles the launch it still owns,
    // so the flow never waits forever. A configuration change recreates it with its saved state.
    if (isFinishing && !isChangingConfigurations) settleAbandoned()
    if (current?.get() === this) current = null
    releaseSession()
    super.onDestroy()
  }

  private fun settleAbandoned() {
    val launch = launch
    if (launch == null || settled) return
    if (started) {
      deliver(launch, authTabOutcome ?: RedirectOutcome.UserCancelled("The browser step was closed before it finished"))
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
    if (launch.path == BrowserPath.CustomTabs && launch.customTab && launch.trustedWebActivity) {
      sessionBinding =
        CustomTabsSessionBinding(this, launch.browserPackage, SESSION_TIMEOUT_MILLIS) { session ->
          // The flow may have been cancelled, or a newer launch taken, while the browser bound.
          if (!settled && this.launch === launch && !isFinishing && !isDestroyed) {
            if (session == null) Log.w(TAG, "No Custom Tabs session from ${launch.browserPackage}: opening a plain Custom Tab, not a Trusted Web Activity")
            startBrowser(launch) { openCustomTab(launch, session) }
          }
        }
      return
    }
    startBrowser(launch) {
      when (launch.path) {
        BrowserPath.AuthTab -> openAuthTab(launch)
        BrowserPath.CustomTabs -> openCustomTab(launch, null)
      }
    }
  }

  /**
   * While a flow owns the browser step the receiver forwards only its launch's redirect; with none
   * (after process death) it forwards every one. The Auth Tab returns any URL on the redirect's
   * scheme (or https host and path), and its result is final. A redirect to another URL closed the
   * browser all the same, so the step ends as closed, which leaves nothing for
   * `resumePendingAuthorize()`.
   */
  private fun redirectOutcome(launch: BrowserLaunch, uri: Uri): RedirectOutcome =
    if (launch.isRedirect(uri)) launch.redirect(uri) else RedirectOutcome.UserCancelled("The browser was closed by a redirect to another URL")

  private fun startBrowser(launch: BrowserLaunch, open: () -> Unit) {
    try {
      Log.i(TAG, "Opening ${launch.path} in ${launch.browserPackage}")
      started = true
      open()
    } catch (error: ActivityNotFoundException) {
      launchFailed(launch, LaunchFailure.BrowserNotFound(error.message))
      return
    } catch (error: Exception) {
      // No exception of the browser step reaches the app: the flow rejects instead.
      launchFailed(launch, LaunchFailure.StartFailed(error.message, error))
      return
    }
    sink.presented(launch.state, launch.path)
  }

  /**
   * [session] is the Trusted Web Activity's; without one the tab opens as a plain Custom Tab, on the
   * warm-up's session when `prefetchConfiguration` warmed up this browser.
   */
  private fun openCustomTab(launch: BrowserLaunch, session: CustomTabsSession?) {
    val intent =
      if (launch.customTab) {
        val tabSession = session ?: WarmSession.take(launch.browserPackage)
        val builder = if (tabSession != null) CustomTabsIntent.Builder(tabSession) else CustomTabsIntent.Builder()
        val customTabs = builder.setEphemeralBrowsingEnabled(launch.ephemeral).build()
        if (session != null) {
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
    val redirect = checkNotNull(launch.authTab) { "The Auth Tab launch has no redirect" }
    releaseAuthTab()
    val launcher = registerAuthTab(authTabKeys.next(launch.state))
    when (redirect) {
      is AuthTabRedirect.Scheme -> authTabIntent.launch(launcher, launch.browserUri(), redirect.scheme)
      is AuthTabRedirect.Https -> authTabIntent.launch(launcher, launch.browserUri(), redirect.host, redirect.path)
    }
  }

  private fun registerAuthTab(key: String): ActivityResultLauncher<Intent> =
    activityResultRegistry
      .register(key, AuthTabIntent.AuthenticateUserResultContract()) { onAuthTabResult(key, it) }
      .also { authTabLauncher = it }

  // A result still in flight for a released key stays in the registry and is never delivered.
  private fun releaseAuthTab() {
    authTabKeys.release()
    authTabLauncher?.unregister()
    authTabLauncher = null
  }

  private fun onAuthTabResult(key: String, result: AuthTabIntent.AuthResult) {
    val launch = launch ?: return
    // The result of an older launch's tab (a newer launch cleared it) neither settles nor finishes the
    // newer one. A cancel under the current key is a real one.
    if (settled || !authTabKeys.accepts(key)) return
    val uri = result.resultUri
    authTabOutcome = AuthTabResults.outcome(result.resultCode, uri != null) { redirectOutcome(launch, requireNotNull(uri)) }
  }

  private fun launchFailed(launch: BrowserLaunch, failure: LaunchFailure) {
    settled = true
    releaseAuthTab()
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
    releaseAuthTab()
    // One delivery object per settlement: its identity is what the stash and coordinator track.
    val recoverable = launch.kind == FlowKind.Authorize && outcome !is RedirectOutcome.UserCancelled
    sink.deliver(Delivery(Any(), launch.state, launch.kind, outcome, recoverable))
  }

  private fun releaseSession() {
    sessionBinding?.release()
    sessionBinding = null
  }

  private fun finishSettled() {
    settled = true
    releaseAuthTab()
    finish()
  }

  internal companion object {
    private const val TAG = "RNAppAuth"
    private const val EXTRA_CANCEL = "com.rnappauth.cancel"
    private const val KEY_LAUNCH = "com.rnappauth.launch"
    private const val KEY_STARTED = "com.rnappauth.started"
    private const val KEY_SETTLED = "com.rnappauth.settled"
    private const val KEY_AUTH_TAB = "com.rnappauth.authTab"
    private const val KEY_AUTH_TAB_SEQUENCE = "com.rnappauth.authTabSequence"

    // How long a Trusted Web Activity launch waits for the browser's Custom Tabs session, as AppAuth.
    private const val SESSION_TIMEOUT_MILLIS = 1000L

    // The instance of this process, for cancel(); main thread only.
    private var current: WeakReference<RNAppAuthActivity>? = null

    internal fun launchIntent(context: Context, launch: BrowserLaunch): Intent =
      Intent(context, RNAppAuthActivity::class.java).putExtras(launch.toBundle())

    /**
     * Brings the activity back to the top with a cancel extra naming the launch: CLEAR_TOP removes
     * the browser above it, and the activity finishes without delivering. Only for the launch whose
     * request carries [state]: an instance that has taken a newer launch keeps it. Main thread.
     */
    internal fun closeBrowser(state: String) {
      val activity = current?.get() ?: return
      if (activity.isFinishing || activity.isDestroyed || activity.launch?.state != state) return
      activity.startActivity(
        Intent(activity, RNAppAuthActivity::class.java)
          .putExtra(EXTRA_CANCEL, state)
          .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
      )
    }
  }
}
