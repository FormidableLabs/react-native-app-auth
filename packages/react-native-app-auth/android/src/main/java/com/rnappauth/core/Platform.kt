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
import com.rnappauth.requests.ServiceConfigurationRequest

/**
 * A provider's endpoints as the platform built them ([native] is AppAuth's configuration object),
 * with what the core needs to know: the authorization endpoint to warm up, and the issuer policy
 * the RFC 9207 check applies to authorize flows that use it.
 */
class ServiceConfig(
  val authorizationEndpoint: String?,
  val issuerPolicy: IssuerPolicy,
  val native: Any,
)

sealed interface ConfigurationResult {
  class Found(val configuration: ServiceConfig) : ConfigurationResult

  class Failed(val failure: Failure) : ConfigurationResult
}

sealed interface LaunchOutcome {
  /** The browser activity was started; a result will follow through the activity result. */
  data object Presented : LaunchOutcome

  class Failed(val failure: LaunchFailure) : LaunchOutcome

  /** The flow was settled (cancelled) before the browser opened, so it was not opened. */
  data object Skipped : LaunchOutcome
}

/**
 * The options the code exchange of one authorize (or resume) call uses, captured when that call
 * starts, so no later call can change them (I6).
 */
data class ExchangeOptions(
  val connection: ConnectionOptions,
  val clientSecret: String?,
  val clientAuthMethod: String,
  val additionalParameters: Map<String, String>,
)

/**
 * What the core needs from Android and AppAuth. Callbacks may arrive on any thread. Every method
 * reports through its callback, also when it fails; none may throw after it returned.
 */
interface Platform {
  /** Endpoints passed by the app. Throws [IllegalArgumentException] when they are unusable. */
  fun configurationFrom(endpoints: ServiceConfigurationRequest, issuer: String?): ServiceConfig

  /** OpenID discovery for [issuer]. */
  fun fetchConfiguration(issuer: String, connection: ConnectionOptions, done: (ConfigurationResult) -> Unit)

  /** Opens the browser for an authorization request; checks [shouldLaunch] right before it does. */
  fun launchAuthorization(
    configuration: ServiceConfig,
    request: AuthorizeRequest,
    shouldLaunch: () -> Boolean,
    done: (LaunchOutcome) -> Unit,
  )

  fun launchEndSession(
    configuration: ServiceConfig,
    request: LogoutRequest,
    shouldLaunch: () -> Boolean,
    done: (LaunchOutcome) -> Unit,
  )

  /** Exchanges the code of [delivery] (a successful authorization response). */
  fun exchangeCode(delivery: Delivery, options: ExchangeOptions, done: (Settlement) -> Unit)

  fun refresh(configuration: ServiceConfig, request: RefreshRequest, connection: ConnectionOptions, done: (Settlement) -> Unit)

  fun register(configuration: ServiceConfig, request: RegisterRequest, connection: ConnectionOptions, done: (Settlement) -> Unit)

  /** Warms up the browser that would open, and pre-loads [authorizationEndpoint] when known. */
  fun warmUp(authorizationEndpoint: String?)

  /** Releases what [warmUp] holds. */
  fun release()

  /** Logs a warning for the app developer (Logcat on Android). */
  fun warn(message: String)
}
