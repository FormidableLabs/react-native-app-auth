package com.rnappauth.core

import com.rnappauth.flow.Delivery
import com.rnappauth.flow.Failure
import com.rnappauth.flow.IssuerPolicy
import com.rnappauth.flow.Settlement
import com.rnappauth.protocol.ConnectionOptions
import com.rnappauth.requests.AuthorizeRequest
import com.rnappauth.requests.LogoutRequest
import com.rnappauth.requests.RefreshRequest
import com.rnappauth.requests.RegisterRequest
import com.rnappauth.requests.ServiceConfigurationRequest

/**
 * A [Platform] that records every call and lets the test decide when (and how) each finishes.
 * Discovery answers at once unless [holdDiscovery] is set; launches, exchanges, refreshes and
 * registrations wait for the test.
 */
class FakePlatform : Platform {
  class Launch(
    val configuration: ServiceConfig,
    val authorize: AuthorizeRequest?,
    val logout: LogoutRequest?,
    val shouldLaunch: () -> Boolean,
    val done: (LaunchOutcome) -> Unit,
  )

  class Exchange(val delivery: Delivery, val options: ExchangeOptions, val done: (Settlement) -> Unit)

  class TokenCall(val configuration: ServiceConfig, val connection: ConnectionOptions, val done: (Settlement) -> Unit)

  class Fetch(val issuer: String, val connection: ConnectionOptions, val done: (ConfigurationResult) -> Unit)

  var discoveredPolicy = IssuerPolicy("https://issuer.example", required = false)
  var discoveryFailure: Failure? = null
  var holdDiscovery = false

  val fetches = mutableListOf<Fetch>()
  val explicitConfigurations = mutableListOf<ServiceConfigurationRequest>()
  val launches = mutableListOf<Launch>()
  val exchanges = mutableListOf<Exchange>()
  val refreshes = mutableListOf<TokenCall>()
  val registrations = mutableListOf<TokenCall>()
  val warmUps = mutableListOf<String?>()
  var releases = 0
  var onExchange: ((Exchange) -> Unit)? = null

  override fun configurationFrom(endpoints: ServiceConfigurationRequest, issuer: String?): ServiceConfig {
    explicitConfigurations += endpoints
    require(endpoints.authorizationEndpoint != null && endpoints.tokenEndpoint != null) { "serviceConfiguration is missing an endpoint" }
    return ServiceConfig(endpoints.authorizationEndpoint, IssuerPolicy.NONE, "explicit:${endpoints.authorizationEndpoint}")
  }

  override fun fetchConfiguration(issuer: String, connection: ConnectionOptions, done: (ConfigurationResult) -> Unit) {
    val fetch = Fetch(issuer, connection, done)
    fetches += fetch
    if (!holdDiscovery) answer(fetch)
  }

  fun answer(fetch: Fetch) {
    val failure = discoveryFailure
    fetch.done(
      if (failure != null) {
        ConfigurationResult.Failed(failure)
      } else {
        ConfigurationResult.Found(ServiceConfig("${fetch.issuer}/authorize", discoveredPolicy, "discovered:${fetch.issuer}"))
      },
    )
  }

  override fun launchAuthorization(
    configuration: ServiceConfig,
    request: AuthorizeRequest,
    shouldLaunch: () -> Boolean,
    done: (LaunchOutcome) -> Unit,
  ) {
    launches += Launch(configuration, request, null, shouldLaunch, done)
  }

  override fun launchEndSession(
    configuration: ServiceConfig,
    request: LogoutRequest,
    shouldLaunch: () -> Boolean,
    done: (LaunchOutcome) -> Unit,
  ) {
    launches += Launch(configuration, null, request, shouldLaunch, done)
  }

  /** What the launcher does on the main thread: start the activity if the flow still wants it. */
  fun present(launch: Launch = launches.last()) {
    launch.done(if (launch.shouldLaunch()) LaunchOutcome.Presented else LaunchOutcome.Skipped)
  }

  override fun exchangeCode(delivery: Delivery, options: ExchangeOptions, done: (Settlement) -> Unit) {
    val exchange = Exchange(delivery, options, done)
    exchanges += exchange
    onExchange?.invoke(exchange)
  }

  override fun refresh(configuration: ServiceConfig, request: RefreshRequest, connection: ConnectionOptions, done: (Settlement) -> Unit) {
    refreshes += TokenCall(configuration, connection, done)
  }

  override fun register(configuration: ServiceConfig, request: RegisterRequest, connection: ConnectionOptions, done: (Settlement) -> Unit) {
    registrations += TokenCall(configuration, connection, done)
  }

  override fun warmUp(authorizationEndpoint: String?) {
    warmUps += authorizationEndpoint
  }

  override fun release() {
    releases++
  }

  val warnings = mutableListOf<String>()

  override fun warn(message: String) {
    warnings += message
  }
}
