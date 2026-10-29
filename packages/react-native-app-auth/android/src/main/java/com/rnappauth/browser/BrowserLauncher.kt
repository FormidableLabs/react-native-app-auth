package com.rnappauth.browser

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.browser.customtabs.CustomTabsClient
import com.rnappauth.RNAppAuthActivity
import com.rnappauth.core.LaunchOutcome
import com.rnappauth.core.ServiceConfig
import com.rnappauth.flow.FlowKind
import com.rnappauth.flow.LaunchFailure
import com.rnappauth.protocol.AppAuthRequests
import com.rnappauth.requests.AuthorizeRequest
import com.rnappauth.requests.LogoutRequest
import net.openid.appauth.AuthorizationManagementRequest
import net.openid.appauth.browser.BrowserSelector

/**
 * Starts a flow's browser step: builds AppAuth's request, selects the browser
 * (`androidAllowCustomBrowsers`) and the path (Auth Tab or Custom Tabs), checks on the Custom Tabs
 * path that the redirect reaches RNAppAuthRedirectActivity and on the Auth Tab path that the
 * Auth Tab can take it, and starts RNAppAuthActivity with the launch, which opens the browser and
 * reports back through [BrowserResultSink]. A failure rejects the flow; none reaches the app.
 *
 * Everything runs on the main thread. [shouldLaunch] is asked once every check of the request has
 * passed and records the request's `state` for the flow; the foreground checks follow it, right
 * before the activity starts.
 */
class BrowserLauncher(
  private val context: Context,
  private val currentActivity: () -> Activity?,
) {
  private val main = Handler(Looper.getMainLooper())

  private class Options(
    val browsers: List<String>?,
    val useAuthTab: Boolean,
    val ephemeral: Boolean,
    val trustedWebActivity: Boolean,
  )

  fun launchAuthorization(
    configuration: ServiceConfig,
    request: AuthorizeRequest,
    shouldLaunch: (String?) -> Boolean,
    done: (LaunchOutcome) -> Unit,
  ) {
    val options =
      Options(
        request.androidAllowCustomBrowsers,
        request.androidUseAuthTab,
        request.androidPrefersEphemeralSession,
        request.androidTrustedWebActivity,
      )
    launch(FlowKind.Authorize, options, shouldLaunch, done) { AppAuthRequests.authorization(configuration, request) }
  }

  // The logout request has no TWA flag: a TWA logout page is not a thing apps ask for.
  fun launchEndSession(
    configuration: ServiceConfig,
    request: LogoutRequest,
    shouldLaunch: (String?) -> Boolean,
    done: (LaunchOutcome) -> Unit,
  ) {
    val options = Options(request.androidAllowCustomBrowsers, request.androidUseAuthTab, request.androidPrefersEphemeralSession, false)
    launch(FlowKind.Logout, options, shouldLaunch, done) { AppAuthRequests.endSession(configuration, request) }
  }

  /** Closes the browser of the launch whose request carries [state], if one is showing. */
  fun close(state: String) {
    main.post { RNAppAuthActivity.closeBrowser(state) }
  }

  private fun launch(
    kind: FlowKind,
    options: Options,
    shouldLaunch: (String?) -> Boolean,
    done: (LaunchOutcome) -> Unit,
    build: () -> AuthorizationManagementRequest,
  ) {
    main.post {
      done(
        try {
          start(kind, build(), options, shouldLaunch)
        } catch (error: ActivityNotFoundException) {
          LaunchOutcome.Failed(LaunchFailure.BrowserNotFound(error.message))
        } catch (error: Exception) {
          LaunchOutcome.Failed(LaunchFailure.StartFailed(error.message, error))
        },
      )
    }
  }

  private fun start(
    kind: FlowKind,
    request: AuthorizationManagementRequest,
    options: Options,
    shouldLaunch: (String?) -> Boolean,
  ): LaunchOutcome {
    val browser =
      BrowserSelector.select(context, BrowserAllowList.matcher(options.browsers))
        ?: return LaunchOutcome.Failed(LaunchFailure.BrowserNotFound("No browser that the app allows is installed"))
    val path =
      BrowserPath.select(options.useAuthTab, options.trustedWebActivity, forceCustomTabs()) {
        browser.useCustomTab && CustomTabsClient.isAuthTabSupported(context, browser.packageName)
      }
    val state = checkNotNull(request.state) { "The request has no state" }
    val redirect = BrowserLaunch.redirectUri(request)
    val authTab =
      when (val checked = BrowserPath.check(path, redirect.toString(), receivers(redirect))) {
        is LaunchCheck.Rejected -> return LaunchOutcome.Failed(LaunchFailure.Rejected(checked.failure))
        is LaunchCheck.Ready -> checked.authTab
      }
    val launch =
      BrowserLaunch(
        kind,
        request.jsonSerializeString(),
        state,
        path,
        browser.packageName,
        browser.useCustomTab,
        options.ephemeral,
        options.trustedWebActivity,
        authTab,
      )
    if (!shouldLaunch(state)) return LaunchOutcome.Skipped
    val activity = currentActivity()
    check(activity != null && !activity.isFinishing && !activity.isDestroyed) {
      "No foreground activity available to open the browser"
    }
    check(Foreground.allowsLaunch()) {
      "The app is in the background, so the browser cannot open; start the flow while the app is on screen"
    }
    activity.startActivity(RNAppAuthActivity.launchIntent(activity, launch))
    return LaunchOutcome.Started
  }

  /** The app's own activities that would receive a VIEW intent for [redirect] from a browser. */
  private fun receivers(redirect: Uri): List<String> {
    val intent = Intent(Intent.ACTION_VIEW, redirect).addCategory(Intent.CATEGORY_BROWSABLE).setPackage(context.packageName)
    @Suppress("DEPRECATION")
    return context.packageManager.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY).map { it.activityInfo.name }
  }

  // Debug builds only: `adb shell settings put global rnappauth_force_custom_tabs 1` makes every flow
  // take the Custom Tabs path, so the fallback can be tested on a browser that supports Auth Tab.
  private fun forceCustomTabs(): Boolean =
    (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0 &&
      Settings.Global.getInt(context.contentResolver, FORCE_CUSTOM_TABS, 0) == 1

  companion object {
    const val FORCE_CUSTOM_TABS = "rnappauth_force_custom_tabs"
  }
}
