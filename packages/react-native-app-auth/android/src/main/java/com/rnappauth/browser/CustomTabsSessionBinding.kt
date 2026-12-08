package com.rnappauth.browser

import android.content.ComponentName
import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.browser.customtabs.CustomTabsClient
import androidx.browser.customtabs.CustomTabsServiceConnection
import androidx.browser.customtabs.CustomTabsSession

/**
 * A Custom Tabs session with the browser [browserPackage], which a Trusted Web Activity launch needs:
 * the browser verifies the TWA against the session, and without one it opens a plain Custom Tab.
 * [ready] gets the session once, on the main thread, or null when the browser has no Custom Tabs
 * service, refuses the binding or does not answer within [timeoutMillis]. The binding stays until
 * [release], so the session lives while the browser shows the page.
 */
internal class CustomTabsSessionBinding(
  private val context: Context,
  browserPackage: String,
  timeoutMillis: Long,
  ready: (CustomTabsSession?) -> Unit,
) {
  private val main = Handler(Looper.getMainLooper())
  private var pending: ((CustomTabsSession?) -> Unit)? = ready
  private val timeout = Runnable { answer(null) }
  private var registered = true

  private val connection =
    object : CustomTabsServiceConnection() {
      override fun onCustomTabsServiceConnected(name: ComponentName, client: CustomTabsClient) {
        answer(client.newSession(null))
      }

      override fun onServiceDisconnected(name: ComponentName) = Unit
    }

  init {
    val connected =
      try {
        CustomTabsClient.bindCustomTabsService(context, browserPackage, connection)
      } catch (error: SecurityException) {
        false
      }
    // Android keeps the connection registered even when bindService returns false; release() unbinds it.
    if (connected) main.postDelayed(timeout, timeoutMillis) else main.post { answer(null) }
  }

  /** Whether [ready] has not been called yet. */
  val waiting: Boolean
    get() = pending != null

  /** Drops the answer if it has not come yet, and unbinds. Main thread. */
  fun release() {
    pending = null
    main.removeCallbacks(timeout)
    if (registered) {
      registered = false
      try {
        context.unbindService(connection)
      } catch (error: IllegalArgumentException) {
        // Not registered: the binding threw.
      }
    }
  }

  private fun answer(session: CustomTabsSession?) {
    val ready = pending ?: return
    pending = null
    main.removeCallbacks(timeout)
    ready(session)
  }
}
