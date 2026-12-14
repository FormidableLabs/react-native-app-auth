package com.rnappauth.browser

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.browser.customtabs.CustomTabsCallback
import androidx.browser.customtabs.CustomTabsClient
import androidx.browser.customtabs.CustomTabsServiceConnection
import androidx.browser.customtabs.CustomTabsSession
import net.openid.appauth.browser.BrowserSelector

/**
 * `warmAndPrefetchChrome`: binds the Custom Tabs service of the browser that authorize would open
 * for the same `androidAllowCustomBrowsers` (9.x always bound Chrome), warms it up and pre-loads the
 * authorization endpoint when it is known. Nothing is bound when that browser opens without a tab
 * (an allow-list of plain browsers) or when the list matches nothing. The Auth Tab is served by the
 * same Custom Tabs service. The module holds one binding at a time and releases it in invalidate().
 * The session that pre-loads the page goes to [WarmSession], so the next Custom Tab in that browser
 * opens with it and can use the pre-loaded page.
 */
internal class CustomTabsWarmup(private val context: Context) {
  private var connection: CustomTabsServiceConnection? = null

  @Synchronized
  fun warmUp(url: String?, browsers: List<String>?) {
    val browser = BrowserSelector.select(context, BrowserAllowList.matcher(browsers)) ?: return
    if (browser.useCustomTab != true) return
    release()
    val binding =
      object : CustomTabsServiceConnection() {
        override fun onCustomTabsServiceConnected(name: ComponentName, client: CustomTabsClient) {
          client.warmup(0)
          val session = client.newSession(CustomTabsCallback()) ?: return
          if (url != null) session.mayLaunchUrl(Uri.parse(url), null, emptyList<Bundle>())
          publish(this, browser.packageName, session)
        }

        override fun onServiceDisconnected(name: ComponentName) = WarmSession.withdraw(this)
      }
    if (CustomTabsClient.bindCustomTabsService(context, browser.packageName, binding)) {
      connection = binding
    }
  }

  /**
   * The service callback runs on the main thread, outside [warmUp] and [release], so it offers the
   * session only while its binding is still the current one.
   */
  @Synchronized
  private fun publish(binding: CustomTabsServiceConnection, browserPackage: String, session: CustomTabsSession) {
    if (connection === binding) WarmSession.offer(binding, browserPackage, session)
  }

  @Synchronized
  fun release() {
    val binding = connection ?: return
    connection = null
    WarmSession.withdraw(binding)
    try {
      context.unbindService(binding)
    } catch (_: IllegalArgumentException) {
      // Already unbound by the system.
    }
  }
}

/**
 * The warm-up's Custom Tabs session, held for the next plain Custom Tab that opens in the same
 * browser: a page pre-loaded with `mayLaunchUrl` is only used by a tab opened on that session. The
 * first such tab takes it; the binding that offered it withdraws it when released or disconnected.
 */
internal object WarmSession {
  private var owner: CustomTabsServiceConnection? = null
  private var browser: String? = null
  private var session: CustomTabsSession? = null

  @Synchronized
  fun offer(owner: CustomTabsServiceConnection, browser: String, session: CustomTabsSession) {
    this.owner = owner
    this.browser = browser
    this.session = session
  }

  @Synchronized
  fun withdraw(owner: CustomTabsServiceConnection) {
    if (this.owner === owner) clear()
  }

  /** The session for a tab in [browserPackage], once; null when the warm-up was for another browser. */
  @Synchronized
  fun take(browserPackage: String): CustomTabsSession? {
    if (browser != browserPackage) return null
    return session.also { clear() }
  }

  private fun clear() {
    owner = null
    browser = null
    session = null
  }
}
