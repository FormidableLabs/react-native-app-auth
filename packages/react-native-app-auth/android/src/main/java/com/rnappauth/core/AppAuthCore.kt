package com.rnappauth.core

import com.rnappauth.browser.AwaitedRedirect
import com.rnappauth.flow.Delivery
import com.rnappauth.flow.Failure
import com.rnappauth.flow.Flow
import com.rnappauth.flow.FlowCommand
import com.rnappauth.flow.FlowCoordinator
import com.rnappauth.flow.FlowKind
import com.rnappauth.flow.FlowState
import com.rnappauth.flow.LaunchFailure
import com.rnappauth.flow.ResumeResult
import com.rnappauth.flow.Settlement
import com.rnappauth.flow.StartResult
import com.rnappauth.protocol.ConnectionOptions
import com.rnappauth.protocol.Endpoint
import com.rnappauth.protocol.Parameters
import com.rnappauth.recovery.RecoveryStash
import com.rnappauth.requests.AuthorizeRequest
import com.rnappauth.requests.LogoutRequest
import com.rnappauth.requests.PrefetchConfigurationRequest
import com.rnappauth.requests.RefreshRequest
import com.rnappauth.requests.RegisterRequest
import com.rnappauth.requests.ResumePendingAuthorizeRequest
import com.rnappauth.requests.RevokeRequest
import com.rnappauth.requests.ServiceConfigurationRequest
import java.net.URI
import java.util.concurrent.ConcurrentHashMap

/** Where a call's result goes: the module adapts it to a React Native promise. */
internal fun interface Reply {
  fun settle(settlement: Settlement)
}

/**
 * What the TurboModule does, without Android or React Native types: each spec method takes its
 * parsed request and a [Reply]. Interactive flows go through the [FlowCoordinator]; everything a call
 * needs (headers, timeout, insecure mode, client secret, exchange options) comes from its own
 * request and travels with it, so no call can change another (I6). The only shared state is the
 * discovery cache, keyed by issuer and insecure mode, which an explicit `serviceConfiguration` and
 * a discovery with headers bypass: a document fetched by an insecure call is never served to a
 * secure one, nor one fetched with headers to any call.
 *
 * Thread safety: methods may be called from any thread. Commands run on the thread of the event
 * that produced them, after the coordinator's lock is released.
 */
internal class AppAuthCore(private val platform: Platform, stash: RecoveryStash<Delivery>) {
  /**
   * A flow's per-call data: where it settles, its exchange options, the redirect URL its request
   * names, and how it opens its browser.
   */
  class Call(
    val reply: Reply,
    val exchange: ExchangeOptions?,
    val redirectUrl: String?,
    val launch: (Flow<Call>) -> Unit,
  )

  private val coordinator = FlowCoordinator<Call>(stash)
  private val configurations = ConcurrentHashMap<CacheKey, ServiceConfig>()

  // Whether this module ever started a logout, which a logout result could then belong to.
  @Volatile private var logoutStarted = false

  private data class CacheKey(val issuer: String, val insecure: Boolean)

  val flowState: FlowState get() = coordinator.state
  val ignoredEvents: Int get() = coordinator.ignoredEvents

  fun prefetchConfiguration(request: PrefetchConfigurationRequest, reply: Reply) {
    val connection =
      ConnectionOptions.of(
        Endpoint.Authorize,
        request.customHeaders,
        request.additionalHeaders,
        request.connectionTimeoutMillis,
        request.dangerouslyAllowInsecureHttpRequests,
      )
    val done = { result: ConfigurationResult ->
      if (request.warmAndPrefetchChrome) {
        // The browser preloads only a page authorize would open; it still warms up without one.
        val endpoint =
          (result as? ConfigurationResult.Found)?.configuration?.authorizationEndpoint?.takeIf {
            BrowserEndpoints.failure(it, "authorizationEndpoint", request.dangerouslyAllowInsecureHttpRequests) == null
          }
        // A discovery that answers after invalidate() must not bind a browser again. The check and
        // the warm-up hold the lock invalidate() releases under, so the release cannot fall between them.
        synchronized(lifecycle) {
          if (!invalidated) platform.warmUp(endpoint, request.androidAllowCustomBrowsers)
        }
      }
      when (result) {
        is ConfigurationResult.Found -> reply.settle(Settlement.Success(true))
        is ConfigurationResult.Failed -> reply.settle(Settlement.Rejected(result.failure))
      }
    }
    // Explicit endpoints are not cached: they skip the `iss` check, so an issuer-only call discovers.
    configuration(request.issuer, request.serviceConfiguration, connection, done)
  }

  // Refresh and register discover with the call's additional headers, timeout and http rule; their
  // endpoint's customHeaders group goes only on the POST.
  fun register(request: RegisterRequest, reply: Reply) {
    val connection =
      ConnectionOptions.of(
        Endpoint.Register,
        request.customHeaders,
        request.additionalHeaders,
        request.connectionTimeoutMillis,
        request.dangerouslyAllowInsecureHttpRequests,
      )
    val discovery =
      ConnectionOptions.of(
        null,
        null,
        request.additionalHeaders,
        request.connectionTimeoutMillis,
        request.dangerouslyAllowInsecureHttpRequests,
      )
    configuration(request.issuer, request.serviceConfiguration, discovery) { result ->
      when (result) {
        is ConfigurationResult.Failed -> reply.settle(Settlement.Rejected(result.failure))
        is ConfigurationResult.Found -> platform.register(result.configuration, request, connection, reply::settle)
      }
    }
  }

  fun refresh(request: RefreshRequest, reply: Reply) {
    val connection =
      ConnectionOptions.of(
        Endpoint.Token,
        request.customHeaders,
        request.additionalHeaders,
        request.connectionTimeoutMillis,
        request.dangerouslyAllowInsecureHttpRequests,
      )
    val discovery =
      ConnectionOptions.of(
        null,
        null,
        request.additionalHeaders,
        request.connectionTimeoutMillis,
        request.dangerouslyAllowInsecureHttpRequests,
      )
    configuration(request.issuer, request.serviceConfiguration, discovery) { result ->
      when (result) {
        is ConfigurationResult.Failed -> reply.settle(Settlement.Rejected(result.failure))
        is ConfigurationResult.Found -> platform.refresh(result.configuration, request, connection, reply::settle)
      }
    }
  }

  /**
   * Token revocation. It takes no flow slot, like refresh. An explicit endpoint is used as it is;
   * otherwise the issuer's discovery document names it, from the cache when a cached document does.
   */
  fun revoke(request: RevokeRequest, reply: Reply) {
    val connection =
      ConnectionOptions.of(
        null,
        null,
        null,
        request.connectionTimeoutMillis,
        request.dangerouslyAllowInsecureHttpRequests,
      )
    val explicit = request.revocationEndpoint
    if (explicit != null) {
      platform.revoke(explicit, request, connection, reply::settle)
      return
    }
    val issuer = request.issuer
    if (issuer == null) {
      reply.settle(Settlement.Rejected(Failure(CONFIGURATION_ERROR, "Pass an issuer or a revocationEndpoint")))
      return
    }
    val key = CacheKey(issuer, connection.allowInsecureHttp)
    val cached = configurations[key]?.revocationEndpoint
    if (cached != null) {
      platform.revoke(cached, request, connection, reply::settle)
      return
    }
    // A cached document without one: discover again, and keep the cached entry for the other calls.
    platform.fetchConfiguration(issuer, connection) { result ->
      when (result) {
        is ConfigurationResult.Failed -> reply.settle(Settlement.Rejected(result.failure))
        is ConfigurationResult.Found -> {
          configurations.putIfAbsent(key, result.configuration)
          val endpoint = result.configuration.revocationEndpoint
          if (endpoint == null) {
            reply.settle(Settlement.Rejected(Failure(SERVICE_CONFIGURATION_FETCH_ERROR, NO_REVOCATION_ENDPOINT)))
          } else {
            platform.revoke(endpoint, request, connection, reply::settle)
          }
        }
      }
    }
  }

  fun authorize(request: AuthorizeRequest, reply: Reply) {
    val exchange =
      ExchangeOptions(
        connection =
          ConnectionOptions.of(
            Endpoint.Token,
            request.customHeaders,
            request.additionalHeaders,
            request.connectionTimeoutMillis,
            request.dangerouslyAllowInsecureHttpRequests,
          ),
        clientSecret = request.clientSecret,
        clientAuthMethod = request.clientAuthMethod,
        additionalParameters = Parameters.forCodeExchange(request.additionalParameters),
      )
    val discovery =
      ConnectionOptions.of(
        Endpoint.Authorize,
        request.customHeaders,
        request.additionalHeaders,
        request.connectionTimeoutMillis,
        request.dangerouslyAllowInsecureHttpRequests,
      )
    start(FlowKind.Authorize, request.skipCodeExchange, reply, exchange, request.redirectUrl) { flow ->
      configuration(request.issuer, request.serviceConfiguration, discovery) { result ->
        val secure =
          BrowserEndpoints.require(result, "authorizationEndpoint", request.dangerouslyAllowInsecureHttpRequests) {
            it.authorizationEndpoint
          }
        launch(flow, secure) { configuration, shouldLaunch, done ->
          platform.launchAuthorization(configuration, request, shouldLaunch, done)
        }
      }
    }
  }

  fun logout(request: LogoutRequest, reply: Reply) {
    // 9.x sent no headers for logout and used the default timeout; the request carries neither.
    val discovery =
      ConnectionOptions.of(
        null,
        null,
        null,
        ConnectionOptions.DEFAULT_TIMEOUT_MILLIS,
        request.dangerouslyAllowInsecureHttpRequests,
      )
    start(FlowKind.Logout, false, reply, null, request.postLogoutRedirectUrl) { flow ->
      configuration(request.issuer, request.serviceConfiguration, discovery) { result ->
        val secure =
          BrowserEndpoints.require(requireEndSession(result), "endSessionEndpoint", request.dangerouslyAllowInsecureHttpRequests) {
            it.endSessionEndpoint
          }
        launch(flow, secure) { configuration, shouldLaunch, done ->
          platform.launchEndSession(configuration, request, shouldLaunch, done)
        }
      }
    }
  }

  fun resumePendingAuthorize(request: ResumePendingAuthorizeRequest, reply: Reply) {
    val exchange =
      ExchangeOptions(
        connection =
          ConnectionOptions.of(
            Endpoint.Token,
            request.customHeaders,
            request.additionalHeaders,
            request.connectionTimeoutMillis,
            request.dangerouslyAllowInsecureHttpRequests,
          ),
        clientSecret = request.clientSecret,
        clientAuthMethod = request.clientAuthMethod,
        additionalParameters = Parameters.forCodeExchange(request.additionalParameters),
      )
    when (val result = coordinator.resume(request.skipCodeExchange, Call(reply, exchange, redirectUrl = null) {})) {
      is ResumeResult.Nothing -> reply.settle(Settlement.Success(null))
      is ResumeResult.Claimed -> run(result.commands)
    }
  }

  /**
   * Resolves `true` when a launching or waiting flow was cancelled; its promise is settled
   * first, then its browser is closed if it is showing.
   */
  fun cancel(reply: Reply) {
    val result = coordinator.cancel()
    run(result.commands)
    // Only the cancelled flow's own browser step: a newer flow's launch may already be on its way.
    if (result.cancelled) result.state?.let(platform::closeBrowser)
    reply.settle(Settlement.Success(result.cancelled))
  }

  /**
   * A browser result. A logout result that reaches a module that never started a logout was for a
   * flow of an earlier module (the app was reloaded or restarted while the browser was open): it is
   * dropped, and nothing can claim it, so say so. A late or duplicate result of this module's own
   * logout is ignored quietly.
   */
  fun onBrowserResult(delivery: Delivery) = acceptBrowserResult(delivery)()

  /** [onBrowserResult] in two steps: the decision now, and the returned work after a caller's lock. */
  fun acceptBrowserResult(delivery: Delivery): () -> Unit {
    val commands = coordinator.deliver(delivery)
    return {
      if (delivery.kind == FlowKind.Logout && commands.isEmpty() && !logoutStarted) platform.warn(DROPPED_LOGOUT_WARNING)
      run(commands)
    }
  }

  /** The `state` a redirect must carry while a flow owns the browser step, or null when none does. */
  fun awaitedRedirectState(): String? = coordinator.awaitedRedirectState()

  /** The launch that owns the browser step: its `state`, redirect URL and whether its browser shows. Null when none does. */
  fun awaitedRedirect(): AwaitedRedirect? =
    coordinator.browserStepOwner()?.let { (flow, open) ->
      flow.expectedState?.let { AwaitedRedirect(it, flow.context.redirectUrl, open) }
    }

  /** Whether the flow whose request carries [state] still wants its browser opened. */
  fun shouldOpenBrowser(state: String): Boolean = coordinator.isLaunching(state)

  /** The browser of the flow whose request carries [state] is showing. */
  fun onBrowserPresented(state: String) = run(coordinator.presented(state))

  /** The browser of the flow whose request carries [state] could not be opened. */
  fun onBrowserLaunchFailed(state: String, failure: LaunchFailure) = run(coordinator.launchFailed(state, failure))

  private val lifecycle = Any()
  private var invalidated = false

  /** The module is going away: release the warm-up, and start no new one from a late discovery. */
  fun invalidate() {
    synchronized(lifecycle) {
      invalidated = true
      platform.release()
    }
  }

  private fun start(
    kind: FlowKind,
    skipCodeExchange: Boolean,
    reply: Reply,
    exchange: ExchangeOptions?,
    redirectUrl: String?,
    launch: (Flow<Call>) -> Unit,
  ) {
    when (val result = coordinator.start(kind, skipCodeExchange, Call(reply, exchange, redirectUrl, launch))) {
      is StartResult.Rejected -> reply.settle(Settlement.Rejected(result.failure))
      is StartResult.Started -> {
        if (kind == FlowKind.Logout) logoutStarted = true
        if (result.discardedOrphan) platform.warn(DISCARDED_ORPHAN_WARNING)
        run(result.commands)
      }
    }
  }

  /** A logout needs an end-session endpoint; AppAuth's request builder throws without one. */
  private fun requireEndSession(result: ConfigurationResult): ConfigurationResult =
    if (result is ConfigurationResult.Found && result.configuration.endSessionEndpoint == null) {
      ConfigurationResult.Failed(Failure(CONFIGURATION_ERROR, NO_END_SESSION_ENDPOINT))
    } else {
      result
    }

  private fun launch(
    flow: Flow<Call>,
    result: ConfigurationResult,
    open: (ServiceConfig, (String?) -> Boolean, (LaunchOutcome) -> Unit) -> Unit,
  ) {
    when (result) {
      is ConfigurationResult.Failed -> run(coordinator.launchFailed(flow, LaunchFailure.Rejected(result.failure)))
      is ConfigurationResult.Found -> {
        flow.issuerPolicy = result.configuration.issuerPolicy
        if (!coordinator.isLaunching(flow)) return
        open(result.configuration, { state -> coordinator.prepareLaunch(flow, state) }) { outcome ->
          when (outcome) {
            is LaunchOutcome.Presented -> run(coordinator.presented(flow))
            is LaunchOutcome.Failed -> run(coordinator.launchFailed(flow, outcome.failure))
            // The browser activity reports through onBrowserPresented / onBrowserLaunchFailed.
            is LaunchOutcome.Started -> Unit
            is LaunchOutcome.Skipped -> Unit
          }
        }
      }
    }
  }

  /**
   * Explicit endpoints win, then the cache, then discovery, whose result is cached per issuer and
   * insecure mode, so a secure call always fetches over https itself. A discovery that sends a
   * header neither reads nor fills the cache: the document can depend on the header (a tenant, an
   * API gateway key), and the key holds no header values.
   */
  private fun configuration(
    issuer: String?,
    explicit: ServiceConfigurationRequest?,
    connection: ConnectionOptions,
    done: (ConfigurationResult) -> Unit,
  ) {
    if (explicit != null) {
      done(explicitConfiguration(explicit, issuer))
      return
    }
    if (issuer == null) {
      done(ConfigurationResult.Failed(Failure(CONFIGURATION_ERROR, "Pass an issuer or a serviceConfiguration")))
      return
    }
    if (connection.headers.isNotEmpty()) {
      platform.fetchConfiguration(issuer, connection, done)
      return
    }
    val key = CacheKey(issuer, connection.allowInsecureHttp)
    val cached = configurations[key]
    if (cached != null) {
      done(ConfigurationResult.Found(cached))
      return
    }
    platform.fetchConfiguration(issuer, connection) { result ->
      if (result is ConfigurationResult.Found) {
        configurations[key] = result.configuration
      }
      done(result)
    }
  }

  private fun explicitConfiguration(explicit: ServiceConfigurationRequest, issuer: String?): ConfigurationResult {
    malformedEndpoint(explicit)?.let { key ->
      return ConfigurationResult.Failed(Failure(CONFIGURATION_ERROR, "serviceConfiguration.$key is not a URL"))
    }
    return try {
      ConfigurationResult.Found(platform.configurationFrom(explicit, issuer))
    } catch (error: IllegalArgumentException) {
      ConfigurationResult.Failed(Failure(CONFIGURATION_ERROR, error.message, error))
    }
  }

  /**
   * The first endpoint that is not an absolute URL with a scheme and a host
   * (test-fixtures/endpoint-urls.json). AppAuth's `Uri.parse` accepts any string, so without this
   * check a bad endpoint fails later, at the step that uses it.
   */
  private fun malformedEndpoint(explicit: ServiceConfigurationRequest): String? =
    listOf(
      "authorizationEndpoint" to explicit.authorizationEndpoint,
      "tokenEndpoint" to explicit.tokenEndpoint,
      "registrationEndpoint" to explicit.registrationEndpoint,
      "endSessionEndpoint" to explicit.endSessionEndpoint,
    ).firstOrNull { (_, value) -> value != null && hostOf(value).isNullOrEmpty() }?.first

  /**
   * The host of an absolute URL. `URI.host` is null for a host it cannot name (`keycloak_dev`,
   * `例え.jp`), so the host is then read from the authority, without user info and a port of digits;
   * any other port makes the endpoint malformed.
   */
  private fun hostOf(value: String): String? {
    val uri = runCatching { URI(value) }.getOrNull() ?: return null
    if (uri.scheme == null) return null
    uri.host?.let { return it }
    val authority = uri.rawAuthority?.substringAfterLast('@') ?: return null
    val hostEnd =
      if (authority.startsWith("[")) {
        authority.indexOf(']') + 1
      } else {
        authority.lastIndexOf(':').takeIf { it >= 0 } ?: authority.length
      }
    if (hostEnd <= 0) return null
    val port = authority.substring(hostEnd)
    if (port.isNotEmpty() && !(port.startsWith(":") && port.drop(1).all { it in '0'..'9' })) return null
    return authority.substring(0, hostEnd)
  }

  private fun run(commands: List<FlowCommand<Call>>) {
    for (command in commands) {
      when (command) {
        is FlowCommand.Launch -> command.flow.context.launch(command.flow)
        is FlowCommand.Exchange -> exchange(command.flow, command.delivery)
        is FlowCommand.Settle -> command.flow.context.reply.settle(command.settlement)
      }
    }
  }

  private fun exchange(flow: Flow<Call>, delivery: Delivery) {
    val options = checkNotNull(flow.context.exchange) { "An authorize flow always has exchange options" }
    platform.exchangeCode(delivery, options) { settlement -> run(coordinator.exchangeFinished(flow, settlement)) }
  }

  companion object {
    const val CONFIGURATION_ERROR = "configuration_error"

    const val NO_END_SESSION_ENDPOINT = "The service configuration has no endSessionEndpoint"

    const val SERVICE_CONFIGURATION_FETCH_ERROR = "service_configuration_fetch_error"

    const val NO_REVOCATION_ENDPOINT = "The openid config does not specify a revocation endpoint"

    const val DROPPED_LOGOUT_WARNING =
      "A logout finished in the browser after the app was reloaded or restarted, so its result was dropped. " +
        "Only authorize results can be recovered with resumePendingAuthorize()."

    const val DISCARDED_ORPHAN_WARNING =
      "A recovered authorization result was discarded because a new authorize or logout started. " +
        "Call resumePendingAuthorize() before authorize() at startup to claim it."
  }
}
