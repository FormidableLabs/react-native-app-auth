package com.rnappauth

import android.app.Activity
import android.content.Context
import android.util.Log
import com.rnappauth.browser.BrowserLauncher
import com.rnappauth.browser.CustomTabsWarmup
import com.rnappauth.core.ConfigurationResult
import com.rnappauth.core.ExchangeOptions
import com.rnappauth.core.LaunchOutcome
import com.rnappauth.core.Platform
import com.rnappauth.core.ServiceConfig
import com.rnappauth.flow.Delivery
import com.rnappauth.flow.Settlement
import com.rnappauth.protocol.AppAuthProtocol
import com.rnappauth.protocol.AppAuthRequests
import com.rnappauth.protocol.ConnectionOptions
import com.rnappauth.protocol.HttpConnectionBuilder
import com.rnappauth.protocol.Revocation
import com.rnappauth.requests.AuthorizeRequest
import com.rnappauth.requests.LogoutRequest
import com.rnappauth.requests.RefreshRequest
import com.rnappauth.requests.RegisterRequest
import com.rnappauth.requests.RevokeRequest
import com.rnappauth.requests.ServiceConfigurationRequest
import kotlin.concurrent.thread

/** The [Platform] the module runs on: AppAuth for the protocol, our activities for the browser step. */
internal class AndroidPlatform(context: Context, currentActivity: () -> Activity?) : Platform {
  private val protocol = AppAuthProtocol(context)
  private val launcher = BrowserLauncher(context, currentActivity)
  private val warmup = CustomTabsWarmup(context)

  override fun configurationFrom(endpoints: ServiceConfigurationRequest, issuer: String?): ServiceConfig =
    AppAuthRequests.configuration(endpoints)

  override fun fetchConfiguration(issuer: String, connection: ConnectionOptions, done: (ConfigurationResult) -> Unit) =
    protocol.fetchConfiguration(issuer, connection, done)

  override fun launchAuthorization(
    configuration: ServiceConfig,
    request: AuthorizeRequest,
    shouldLaunch: (String?) -> Boolean,
    done: (LaunchOutcome) -> Unit,
  ) = launcher.launchAuthorization(configuration, request, shouldLaunch, done)

  override fun launchEndSession(
    configuration: ServiceConfig,
    request: LogoutRequest,
    shouldLaunch: (String?) -> Boolean,
    done: (LaunchOutcome) -> Unit,
  ) = launcher.launchEndSession(configuration, request, shouldLaunch, done)

  override fun closeBrowser(state: String) = launcher.close(state)

  override fun exchangeCode(delivery: Delivery, options: ExchangeOptions, done: (Settlement) -> Unit) =
    protocol.exchangeCode(delivery, options, done)

  override fun refresh(
    configuration: ServiceConfig,
    request: RefreshRequest,
    connection: ConnectionOptions,
    done: (Settlement) -> Unit,
  ) = protocol.refresh(configuration, request, connection, done)

  override fun register(
    configuration: ServiceConfig,
    request: RegisterRequest,
    connection: ConnectionOptions,
    done: (Settlement) -> Unit,
  ) = protocol.register(configuration, request, connection, done)

  override fun revoke(endpoint: String, request: RevokeRequest, connection: ConnectionOptions, done: (Settlement) -> Unit) {
    thread(name = "RNAppAuth revoke") { done(Revocation.post(endpoint, request, HttpConnectionBuilder(connection))) }
  }

  override fun warmUp(authorizationEndpoint: String?, browsers: List<String>?) =
    warmup.warmUp(authorizationEndpoint, browsers)

  override fun release() = warmup.release()

  override fun warn(message: String) {
    Log.w(TAG, message)
  }

  private companion object {
    const val TAG = "RNAppAuth"
  }
}
