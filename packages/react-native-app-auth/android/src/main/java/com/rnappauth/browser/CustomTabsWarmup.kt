package com.rnappauth.browser

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.browser.customtabs.CustomTabsCallback
import androidx.browser.customtabs.CustomTabsClient
import androidx.browser.customtabs.CustomTabsServiceConnection
import net.openid.appauth.browser.AnyBrowserMatcher
import net.openid.appauth.browser.BrowserSelector

/**
 * `warmAndPrefetchChrome`: binds the Custom Tabs service of the browser AppAuth would select (9.x
 * always bound Chrome), warms it up and pre-loads the authorization endpoint when it is known. The
 * module holds one binding at a time and releases it in invalidate().
 */
class CustomTabsWarmup(private val context: Context) {
  private var connection: CustomTabsServiceConnection? = null

  @Synchronized
  fun warmUp(url: String?) {
    val browser = BrowserSelector.select(context, AnyBrowserMatcher.INSTANCE) ?: return
    if (browser.useCustomTab != true) return
    release()
    val binding =
      object : CustomTabsServiceConnection() {
        override fun onCustomTabsServiceConnected(name: ComponentName, client: CustomTabsClient) {
          client.warmup(0)
          if (url != null) {
            client.newSession(CustomTabsCallback())?.mayLaunchUrl(Uri.parse(url), null, emptyList<Bundle>())
          }
        }

        override fun onServiceDisconnected(name: ComponentName) = Unit
      }
    if (CustomTabsClient.bindCustomTabsService(context, browser.packageName, binding)) {
      connection = binding
    }
  }

  @Synchronized
  fun release() {
    val binding = connection ?: return
    connection = null
    try {
      context.unbindService(binding)
    } catch (_: IllegalArgumentException) {
      // Already unbound by the system.
    }
  }
}
