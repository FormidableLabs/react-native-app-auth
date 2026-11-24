package com.rnappauth.core

import com.rnappauth.flow.Delivery
import com.rnappauth.flow.Failure
import com.rnappauth.flow.IssuerPolicy
import com.rnappauth.flow.LaunchFailure
import com.rnappauth.flow.Settlement
import com.rnappauth.protocol.ConnectionOptions
import com.rnappauth.requests.AuthorizeRequest
import com.rnappauth.requests.LogoutRequest
import com.rnappauth.requests.RefreshRequest
import com.rnappauth.requests.RegisterRequest
import com.rnappauth.requests.RevokeRequest
import com.rnappauth.requests.ServiceConfigurationRequest

/**
 * A provider's endpoints as the platform built them ([native] is AppAuth's configuration object),
 * with what the core needs to know: the authorization endpoint to warm up, the end-session endpoint
 * a logout needs, and the issuer policy the RFC 9207 check applies to authorize flows that use it.
 */
internal class ServiceConfig(
  val authorizationEndpoint: String?,
  val endSessionEndpoint: String?,
  val issuerPolicy: IssuerPolicy,
  val native: Any,
  /** The discovery document's `revocation_endpoint` when it is a non-empty string; null otherwise. */
  val revocationEndpoint: String? = null,
)

internal sealed interface ConfigurationResult {
  class Found(val configuration: ServiceConfig) : ConfigurationResult

  class Failed(val failure: Failure) : ConfigurationResult
}

internal sealed interface LaunchOutcome {
  /** The browser is showing; its result will follow. */
  data object Presented : LaunchOutcome

  /**
   * The activity that opens the browser was started. It reports through the core's browser events,
   * which name the flow by the `state` passed to `shouldLaunch`: presented or failed, then a result.
   */
  data object Started : LaunchOutcome

  class Failed(val failure: LaunchFailure) : LaunchOutcome

  /** The flow was settled (cancelled) before the browser opened, so it was not opened. */
  data object Skipped : LaunchOutcome
}

/**
 * The options the code exchange of one authorize (or resume) call uses, captured when that call
 * starts, so no later call can change them (I6).
 */
internal data class ExchangeOptions(
  val connection: ConnectionOptions,
  val clientSecret: String?,
  val clientAuthMethod: String,
  val additionalParameters: Map<String, String>,
)

/**
 * What the core needs from Android and AppAuth. Callbacks may arrive on any thread. Every method
 * reports through its callback, also when it fails; none may throw after it returned.
 */
internal interface Platform {
  /** Endpoints passed by the app. Throws [IllegalArgumentException] when they are unusable. */
  fun configurationFrom(endpoints: ServiceConfigurationRequest, issuer: String?): ServiceConfig

  /** OpenID discovery for [issuer]. */
  fun fetchConfiguration(issuer: String, connection: ConnectionOptions, done: (ConfigurationResult) -> Unit)

  /**
   * Opens the browser for an authorization request. Right before it does, it calls [shouldLaunch]
   * with the `state` of the request it built; `false` means the flow no longer wants the browser.
   */
  fun launchAuthorization(
    configuration: ServiceConfig,
    request: AuthorizeRequest,
    shouldLaunch: (state: String?) -> Boolean,
    done: (LaunchOutcome) -> Unit,
  )

  fun launchEndSession(
    configuration: ServiceConfig,
    request: LogoutRequest,
    shouldLaunch: (state: String?) -> Boolean,
    done: (LaunchOutcome) -> Unit,
  )

  /**
   * Closes the browser of the launch whose request carries [state], if it is still showing. Best
   * effort; the flow is settled already.
   */
  fun closeBrowser(state: String)

  /** Exchanges the code of [delivery] (a successful authorization response). */
  fun exchangeCode(delivery: Delivery, options: ExchangeOptions, done: (Settlement) -> Unit)

  fun refresh(configuration: ServiceConfig, request: RefreshRequest, connection: ConnectionOptions, done: (Settlement) -> Unit)

  fun register(configuration: ServiceConfig, request: RegisterRequest, connection: ConnectionOptions, done: (Settlement) -> Unit)

  /**
   * Posts the revocation of [request] to [endpoint] with [connection]: redirects are not followed,
   * plain `http://` needs the call's flag, and the timeout is the call's. Settles with `null` for a
   * 2xx answer, otherwise `revoke_failed`.
   */
  fun revoke(endpoint: String, request: RevokeRequest, connection: ConnectionOptions, done: (Settlement) -> Unit)

  /**
   * Warms up the browser that [browsers] (`androidAllowCustomBrowsers`) selects, and pre-loads
   * [authorizationEndpoint] when known.
   */
  fun warmUp(authorizationEndpoint: String?, browsers: List<String>?)

  /** Releases what [warmUp] holds. */
  fun release()

  /** Logs a warning for the app developer (Logcat on Android). */
  fun warn(message: String)
}
