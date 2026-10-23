package com.rnappauth.browser

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import androidx.browser.customtabs.TrustedWebUtils
import com.rnappauth.core.LaunchOutcome
import com.rnappauth.core.ServiceConfig
import com.rnappauth.flow.LaunchFailure
import com.rnappauth.protocol.AppAuthRequests
import com.rnappauth.protocol.ConnectionOptions
import com.rnappauth.requests.AuthorizeRequest
import com.rnappauth.requests.LogoutRequest
import net.openid.appauth.AuthorizationService
import kotlin.concurrent.thread

/**
 * Opens the browser through AppAuth, as 9.x did: AppAuth's AuthorizationManagementActivity is
 * started for a result with request code [AUTHORIZATION_REQUEST_CODE] or [END_SESSION_REQUEST_CODE],
 * and the result comes back through the host activity's onActivityResult.
 *
 * Building the intent waits up to a second for AppAuth's Custom Tabs connection, so it runs on a
 * worker thread. The activity starts on the main thread, which then reports [LaunchOutcome.Presented]
 * before any activity result can be handled there.
 */
class BrowserLauncher(
  private val context: Context,
  private val currentActivity: () -> Activity?,
) {
  private val main = Handler(Looper.getMainLooper())

  fun launchAuthorization(
    configuration: ServiceConfig,
    request: AuthorizeRequest,
    shouldLaunch: () -> Boolean,
    done: (LaunchOutcome) -> Unit,
  ) {
    val browsers = request.androidAllowCustomBrowsers
    launch(AUTHORIZATION_REQUEST_CODE, browsers, request.dangerouslyAllowInsecureHttpRequests, shouldLaunch, done) { service ->
      val authorization = AppAuthRequests.authorization(configuration, request)
      val customTabs =
        service.createCustomTabsIntentBuilder()
          .setEphemeralBrowsingEnabled(request.androidPrefersEphemeralSession)
          .build()
      if (request.androidTrustedWebActivity) {
        customTabs.intent.putExtra(TrustedWebUtils.EXTRA_LAUNCH_AS_TRUSTED_WEB_ACTIVITY, true)
      }
      service.getAuthorizationRequestIntent(authorization, customTabs)
    }
  }

  fun launchEndSession(
    configuration: ServiceConfig,
    request: LogoutRequest,
    shouldLaunch: () -> Boolean,
    done: (LaunchOutcome) -> Unit,
  ) {
    val browsers = request.androidAllowCustomBrowsers
    launch(END_SESSION_REQUEST_CODE, browsers, request.dangerouslyAllowInsecureHttpRequests, shouldLaunch, done) { service ->
      service.getEndSessionRequestIntent(AppAuthRequests.endSession(configuration, request))
    }
  }

  private fun launch(
    requestCode: Int,
    browsers: List<String>?,
    allowInsecureHttp: Boolean,
    shouldLaunch: () -> Boolean,
    done: (LaunchOutcome) -> Unit,
    intent: (AuthorizationService) -> Intent,
  ) {
    thread(name = "RNAppAuth-launch") {
      var service: AuthorizationService? = null
      try {
        // No HTTP happens here; the connection options only carry the insecure flag to AppAuth.
        val connection = ConnectionOptions(emptyMap(), ConnectionOptions.DEFAULT_TIMEOUT_MILLIS.toInt(), allowInsecureHttp)
        val owned = AuthorizationService(context, AppAuthRequests.appAuthConfiguration(connection, browsers))
        service = owned
        val browserIntent = intent(owned)
        main.post { start(browserIntent, requestCode, owned, shouldLaunch, done) }
      } catch (error: ActivityNotFoundException) {
        service?.dispose()
        done(LaunchOutcome.Failed(LaunchFailure.BrowserNotFound(error.message)))
      } catch (error: Exception) {
        service?.dispose()
        done(LaunchOutcome.Failed(LaunchFailure.StartFailed(error.message, error)))
      }
    }
  }

  private fun start(
    intent: Intent,
    requestCode: Int,
    service: AuthorizationService,
    shouldLaunch: () -> Boolean,
    done: (LaunchOutcome) -> Unit,
  ) {
    try {
      if (!shouldLaunch()) {
        done(LaunchOutcome.Skipped)
        return
      }
      val activity = currentActivity()
      check(activity != null && !activity.isFinishing && !activity.isDestroyed) {
        "No foreground activity available to open the browser"
      }
      activity.startActivityForResult(intent, requestCode)
      done(LaunchOutcome.Presented)
    } catch (error: ActivityNotFoundException) {
      done(LaunchOutcome.Failed(LaunchFailure.BrowserNotFound(error.message)))
    } catch (error: Exception) {
      done(LaunchOutcome.Failed(LaunchFailure.StartFailed(error.message, error)))
    } finally {
      service.dispose()
    }
  }

  companion object {
    const val AUTHORIZATION_REQUEST_CODE = 52
    const val END_SESSION_REQUEST_CODE = 53
  }
}
