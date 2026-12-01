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
import com.rnappauth.requests.RevokeRequest
import com.rnappauth.requests.ServiceConfigurationRequest

/**
 * A [Platform] that records every call and lets the test decide when (and how) each finishes.
 * Discovery answers at once unless [holdDiscovery] is set; launches, exchanges, refreshes and
 * registrations wait for the test. Like the real connection builder, discovery of an `http://`
 * issuer fails unless the call allows insecure requests.
 */
internal class FakePlatform : Platform {
  /** One launch; [state] is the `state` of the request the platform would have built for it. */
  class Launch(
    val configuration: ServiceConfig,
    val authorize: AuthorizeRequest?,
    val logout: LogoutRequest?,
    val shouldLaunch: (String?) -> Boolean,
    val done: (LaunchOutcome) -> Unit,
    val state: String,
  )

  class Exchange(val delivery: Delivery, val options: ExchangeOptions, val done: (Settlement) -> Unit)

  class TokenCall(val configuration: ServiceConfig, val connection: ConnectionOptions, val done: (Settlement) -> Unit)

  class Revocation(val endpoint: String, val request: RevokeRequest, val connection: ConnectionOptions, val done: (Settlement) -> Unit)

  class Fetch(val issuer: String, val connection: ConnectionOptions, val done: (ConfigurationResult) -> Unit)

  var discoveredPolicy = IssuerPolicy("https://issuer.example", required = false)
  var discoveredAuthorizationEndpoint: ((String) -> String) = { issuer -> "$issuer/authorize" }
  var discoveredEndSessionEndpoint: String? = "https://issuer.example/logout"
  /** The discovered document's revocation endpoint; null means the document names none. */
  var discoveredRevocationEndpoint: ((String) -> String?) = { issuer -> "$issuer/revoke" }
  var discoveryFailure: Failure? = null
  var holdDiscovery = false

  val fetches = mutableListOf<Fetch>()
  val explicitConfigurations = mutableListOf<ServiceConfigurationRequest>()
  val launches = mutableListOf<Launch>()
  val exchanges = mutableListOf<Exchange>()
  val refreshes = mutableListOf<TokenCall>()
  val registrations = mutableListOf<TokenCall>()
  val revocations = mutableListOf<Revocation>()
  val warmUps = mutableListOf<String?>()
  val warmUpBrowsers = mutableListOf<List<String>?>()
  var releases = 0
  var onExchange: ((Exchange) -> Unit)? = null

  override fun configurationFrom(endpoints: ServiceConfigurationRequest, issuer: String?): ServiceConfig {
    explicitConfigurations += endpoints
    require(endpoints.authorizationEndpoint != null && endpoints.tokenEndpoint != null) { "serviceConfiguration is missing an endpoint" }
    return ServiceConfig(
      endpoints.authorizationEndpoint,
      endpoints.endSessionEndpoint,
      IssuerPolicy.NONE,
      "explicit:${endpoints.authorizationEndpoint}",
    )
  }

  override fun fetchConfiguration(issuer: String, connection: ConnectionOptions, done: (ConfigurationResult) -> Unit) {
    val fetch = Fetch(issuer, connection, done)
    fetches += fetch
    if (!holdDiscovery) answer(fetch)
  }

  fun answer(fetch: Fetch) {
    val failure =
      discoveryFailure
        ?: if (fetch.issuer.startsWith("http://") && !fetch.connection.allowInsecureHttp) {
          Failure("service_configuration_fetch_error", "Only https connections are permitted")
        } else {
          null
        }
    fetch.done(
      if (failure != null) {
        ConfigurationResult.Failed(failure)
      } else {
        ConfigurationResult.Found(
          ServiceConfig(
            discoveredAuthorizationEndpoint(fetch.issuer),
            discoveredEndSessionEndpoint,
            discoveredPolicy,
            "discovered:${fetch.issuer}",
            discoveredRevocationEndpoint(fetch.issuer),
          ),
        )
      },
    )
  }

  override fun launchAuthorization(
    configuration: ServiceConfig,
    request: AuthorizeRequest,
    shouldLaunch: (String?) -> Boolean,
    done: (LaunchOutcome) -> Unit,
  ) {
    launches += Launch(configuration, request, null, shouldLaunch, done, "state-${launches.size + 1}")
  }

  override fun launchEndSession(
    configuration: ServiceConfig,
    request: LogoutRequest,
    shouldLaunch: (String?) -> Boolean,
    done: (LaunchOutcome) -> Unit,
  ) {
    launches += Launch(configuration, null, request, shouldLaunch, done, "state-${launches.size + 1}")
  }

  /** The launcher starts the browser activity if the flow still wants it, which reports it showing. */
  fun present(launch: Launch = launches.last()) {
    launch.done(if (launch.shouldLaunch(launch.state)) LaunchOutcome.Presented else LaunchOutcome.Skipped)
  }

  val closedBrowsers = mutableListOf<String>()
  val browsersClosed get() = closedBrowsers.size

  override fun closeBrowser(state: String) {
    closedBrowsers += state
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

  override fun revoke(endpoint: String, request: RevokeRequest, connection: ConnectionOptions, done: (Settlement) -> Unit) {
    revocations += Revocation(endpoint, request, connection, done)
  }

  override fun warmUp(authorizationEndpoint: String?, browsers: List<String>?) {
    warmUps += authorizationEndpoint
    warmUpBrowsers += browsers
  }

  override fun release() {
    releases++
  }

  val warnings = mutableListOf<String>()

  override fun warn(message: String) {
    warnings += message
  }
}
