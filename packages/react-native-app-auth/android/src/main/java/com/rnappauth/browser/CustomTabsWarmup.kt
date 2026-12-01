package com.rnappauth.browser

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.browser.customtabs.CustomTabsCallback
import androidx.browser.customtabs.CustomTabsClient
import androidx.browser.customtabs.CustomTabsServiceConnection
import net.openid.appauth.browser.BrowserSelector

/**
 * `warmAndPrefetchChrome`: binds the Custom Tabs service of the browser that authorize would open
 * for the same `androidAllowCustomBrowsers` (9.x always bound Chrome), warms it up and pre-loads the
 * authorization endpoint when it is known. Nothing is bound when that browser opens without a tab
 * (an allow-list of plain browsers) or when the list matches nothing. The Auth Tab is served by the
 * same Custom Tabs service. The module holds one binding at a time and releases it in invalidate().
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
