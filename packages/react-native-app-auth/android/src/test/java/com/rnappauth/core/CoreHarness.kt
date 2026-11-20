package com.rnappauth.core

import com.rnappauth.flow.CallOptions
import com.rnappauth.flow.Delivery
import com.rnappauth.flow.ExchangeRecord
import com.rnappauth.flow.FakeIntent
import com.rnappauth.flow.FlowHarness
import com.rnappauth.flow.FlowKind
import com.rnappauth.flow.FlowState
import com.rnappauth.flow.IssuerPolicy
import com.rnappauth.flow.LaunchFailure
import com.rnappauth.flow.Probe
import com.rnappauth.flow.Settlement
import com.rnappauth.recovery.RecoveryStash
import com.rnappauth.requests.AuthorizeRequest
import com.rnappauth.requests.CustomHeaders
import com.rnappauth.requests.LogoutRequest
import com.rnappauth.requests.RefreshRequest
import com.rnappauth.requests.ResumePendingAuthorizeRequest

/**
 * The fixture's second binding: the module core, driven with parsed requests the way the TurboModule
 * drives it, over a [FakePlatform]. Each call's options go in as its request's headers, timeout,
 * insecure mode, client secret and authentication method, and each exchange is checked against the
 * call that started its flow, so a call that changed another call's options would show (I6).
 */
internal class CoreHarness : FlowHarness {
  override var stash = RecoveryStash<Delivery> { it.token }
    private set
  private var platform = FakePlatform()
  private var core = AppAuthCore(platform, stash)
  private var ignoredBefore = 0
  private var finished = 0
  private val calls = mutableMapOf<String, CallOptions>()
  private val launchOptions = mutableMapOf<String, CallOptions?>()
  private var resumedOptions: CallOptions? = null
  override val exchanges = mutableListOf<ExchangeRecord>()

  init {
    watch(platform)
  }

  override val state: FlowState get() = core.flowState
  override val ignored: Int get() = ignoredBefore + core.ignoredEvents
  override val hasPendingExchange: Boolean get() = platform.exchanges.size > finished

  override fun start(kind: FlowKind, skipCodeExchange: Boolean, policy: IssuerPolicy, options: CallOptions, probe: Probe) {
    val id = options.headers.getValue("X-Call")
    calls[id] = options
    platform.discoveredPolicy = policy
    // A distinct issuer per call, so each start discovers its own policy instead of the cached one.
    val issuer = "https://issuer.example/$id"
    when (kind) {
      FlowKind.Authorize -> core.authorize(authorizeRequest(issuer, skipCodeExchange, options), probe::settle)
      FlowKind.Logout -> core.logout(logoutRequest(issuer, options), probe::settle)
    }
  }

  // As on Android: the launcher records the request's state and starts RNAppAuthActivity, which
  // reports the browser showing through the sink. `presented` after a cancel models the race where
  // the browser opened before the cancel landed.
  override fun presented(state: String): Boolean {
    val launch = platform.launches.lastOrNull() ?: return false
    launchOptions[state] = launch.authorize?.customHeaders?.token?.get("X-Call")?.let(calls::get)
    launch.shouldLaunch(state)
    launch.done(LaunchOutcome.Started)
    core.onBrowserPresented(state)
    return true
  }

  override fun presentFailed(failure: LaunchFailure): Boolean {
    val launch = platform.launches.lastOrNull() ?: return false
    launch.done(LaunchOutcome.Failed(failure))
    return true
  }

  override fun deliver(delivery: Delivery) = core.onBrowserResult(delivery)

  override fun cancel(): Boolean {
    var cancelled: Boolean? = null
    core.cancel { settlement -> cancelled = (settlement as Settlement.Success).value as Boolean }
    return checkNotNull(cancelled)
  }

  override fun finishExchange(settlement: Settlement) {
    platform.exchanges[finished++].done(settlement)
  }

  override fun resume(skipCodeExchange: Boolean, options: CallOptions, probe: Probe) {
    calls[options.headers.getValue("X-Call")] = options
    resumedOptions = options
    core.resumePendingAuthorize(
      ResumePendingAuthorizeRequest(
        customHeaders = CustomHeaders(authorize = null, token = options.headers, register = null),
        additionalHeaders = null,
        connectionTimeoutMillis = options.timeoutSeconds * 1000,
        dangerouslyAllowInsecureHttpRequests = options.insecure,
        additionalParameters = mapOf("audience" to "api", "nonce" to "browser-only"),
        clientSecret = options.clientSecret,
        clientAuthMethod = options.clientAuthMethod,
        skipCodeExchange = skipCodeExchange,
      ),
      probe::settle,
    )
  }

  override fun concurrentRefresh(options: CallOptions, probe: Probe) {
    core.refresh(
      RefreshRequest(
        issuer = "https://issuer.example/refresh",
        serviceConfiguration = null,
        customHeaders = CustomHeaders(authorize = null, token = options.headers, register = null),
        additionalHeaders = null,
        connectionTimeoutMillis = options.timeoutSeconds * 1000,
        dangerouslyAllowInsecureHttpRequests = options.insecure,
        clientId = "client",
        clientSecret = options.clientSecret,
        redirectUrl = "com.example:/callback",
        refreshToken = "refresh-token",
        scopes = null,
        additionalParameters = mapOf("refresh_only" to "yes"),
        clientAuthMethod = options.clientAuthMethod,
        androidAllowCustomBrowsers = null,
      ),
      probe::settle,
    )
    platform.refreshes.last().done(Settlement.Success("refreshed"))
  }

  override fun processDeath() {
    ignoredBefore += core.ignoredEvents
    stash = RecoveryStash { it.token }
    platform = FakePlatform()
    watch(platform)
    core = AppAuthCore(platform, stash)
    finished = 0
    launchOptions.clear()
  }

  private fun watch(platform: FakePlatform) {
    platform.onExchange = { exchange ->
      val options = exchange.options
      val used =
        CallOptions(
          headers = options.connection.headers,
          timeoutSeconds = options.connection.timeoutMillis / 1000.0,
          insecure = options.connection.allowInsecureHttp,
          clientSecret = options.clientSecret,
          clientAuthMethod = options.clientAuthMethod,
        )
      checkNotNull(calls[options.connection.headers["X-Call"]]) { "An exchange used options no call sent: $used" }
      val expected = exchange.delivery.launchState?.let(launchOptions::get) ?: resumedOptions
      check(options.additionalParameters == mapOf("audience" to "api")) { "Exchange parameters changed: ${options.additionalParameters}" }
      exchanges += ExchangeRecord((exchange.delivery.token as FakeIntent).code, used, expected)
    }
  }

  private fun authorizeRequest(issuer: String, skipCodeExchange: Boolean, options: CallOptions) =
    AuthorizeRequest(
      issuer = issuer,
      serviceConfiguration = null,
      customHeaders = CustomHeaders(authorize = mapOf("X-Discovery" to "yes"), token = options.headers, register = null),
      additionalHeaders = null,
      connectionTimeoutMillis = options.timeoutSeconds * 1000,
      dangerouslyAllowInsecureHttpRequests = options.insecure,
      clientId = "client",
      clientSecret = options.clientSecret,
      redirectUrl = "com.example:/callback",
      scopes = listOf("openid"),
      // `prompt` belongs to the browser request; the exchange must not send it.
      additionalParameters = mapOf("audience" to "api", "prompt" to "login"),
      useNonce = true,
      usePKCE = true,
      clientAuthMethod = options.clientAuthMethod,
      skipCodeExchange = skipCodeExchange,
      androidAllowCustomBrowsers = null,
      androidTrustedWebActivity = false,
      androidPrefersEphemeralSession = false,
      androidUseAuthTab = false,
    )

  private fun logoutRequest(issuer: String, options: CallOptions) =
    LogoutRequest(
      issuer = issuer,
      serviceConfiguration = null,
      idToken = "id-token",
      postLogoutRedirectUrl = "com.example:/logout",
      additionalParameters = null,
      dangerouslyAllowInsecureHttpRequests = options.insecure,
      androidAllowCustomBrowsers = null,
      androidPrefersEphemeralSession = false,
      androidUseAuthTab = false,
    )
}
