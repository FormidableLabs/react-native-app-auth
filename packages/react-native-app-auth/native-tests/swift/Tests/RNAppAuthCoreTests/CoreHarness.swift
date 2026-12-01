import Foundation
@testable import RNAppAuthCore

/// The fixture's second binding: the module core, driven with parsed requests the way the facade
/// drives it, over a `FakePlatform`. Each call's options go in as its request's token headers and
/// timeout, and each exchange is checked against the call that started its flow, so a call that
/// changed another call's options would show (I6).
@MainActor
final class CoreHarness: FlowHarness {
  private var platform = FakePlatform()
  private var core: AppAuthCore
  private var ignoredBefore = 0
  private var finished = 0
  private var calls: [String: CallOptions] = [:]
  // The launch each request `state` was presented for, so a result goes to the session of its launch.
  private var launchByState: [String: Int] = [:]
  private var launchOptions: [String: CallOptions] = [:]
  // Indexes into the platform's pending discoveries, oldest first.
  private var heldDiscoveries: [Int] = []
  private(set) var exchanges: [ExchangeRecord] = []

  init() {
    core = AppAuthCore(platform: platform)
    watch(platform)
  }

  var state: FlowState { core.flowState }
  var ignored: Int { ignoredBefore + core.ignoredEvents }
  var hasPendingExchange: Bool { platform.exchanges.count > finished }

  func start(kind: FlowKind, skipCodeExchange: Bool, policy: IssuerPolicy, options: CallOptions, probe: Probe, discovery: DiscoveryPlan) {
    let id = options.headers["X-Call"]!
    calls[id] = options
    platform.discoveredPolicy = policy
    // The fake reads both when the discovery starts, so a held one finishes with this plan.
    platform.deferDiscovery = discovery.pending
    platform.discoveryFailure = discovery.fails ? discoveryFailure : nil
    let pendingBefore = platform.pendingDiscoveries.count
    defer {
      platform.deferDiscovery = false
      platform.discoveryFailure = nil
      if platform.pendingDiscoveries.count > pendingBefore { heldDiscoveries.append(pendingBefore) }
    }
    // A distinct issuer per call, as each call discovers its own configuration.
    let issuer = "https://issuer.example/\(id)"
    switch kind {
    case .authorize: core.authorize(authorizeRequest(issuer, skipCodeExchange, options), reply: probe.settle)
    case .logout: core.logout(logoutRequest(issuer), reply: probe.settle)
    }
  }

  func discovered() {
    platform.pendingDiscoveries[heldDiscoveries.removeFirst()]()
  }

  // As the adapter does: the session asks whether to open with its request's state, then reports
  // that it is showing. `presented` after a cancel models the race where the cancel landed first.
  func presented(state: String) -> Bool {
    guard let launch = platform.launches.last else { return false }
    launchByState[state] = platform.launches.count - 1
    launchOptions[state] = launch.request?.connection.customHeaders?.token?["X-Call"].flatMap { calls[$0] }
    guard launch.shouldLaunch(state) else {
      launch.done(.skipped)
      return false
    }
    launch.done(.presented)
    return true
  }

  func presentFailed(_ failure: LaunchFailure) -> Bool {
    guard let launch = platform.launches.last else { return false }
    launch.done(.failed(failure))
    return true
  }

  // A session result goes to the core that launched it, through the closure of the launch it was
  // produced for (the last one when the runner never presented that state).
  func deliver(_ delivery: Delivery) -> Bool {
    guard let latest = platform.launches.last else { return false }
    let launch = delivery.launchState.flatMap { launchByState[$0] }.map { platform.launches[$0] } ?? latest
    launch.deliver(delivery)
    return true
  }

  // As the app does: the browser takes it to the background, it becomes active again, and the
  // main queue moves on. The core decides whether that ends the browser step.
  func appReturned(_ abandoned: Delivery) -> Bool {
    let settledBefore = core.flowState
    core.applicationDidEnterBackground()
    core.applicationDidBecomeActive()
    platform.runTurns()
    return settledBefore != core.flowState
  }

  func cancel() -> Bool {
    var cancelled: Bool?
    core.cancel { settlement in
      if case .success(let value) = settlement { cancelled = value as? Bool }
    }
    return cancelled!
  }

  func finishExchange(_ settlement: Settlement) {
    let exchange = platform.exchanges[finished]
    finished += 1
    exchange.done(settlement)
  }

  func resume(probe: Probe) {
    core.resumePendingAuthorize(reply: probe.settle)
  }

  func concurrentRefresh(options: CallOptions, probe: Probe) {
    let request = RefreshRequest(
      issuer: "https://issuer.example/refresh",
      connection: Connection(customHeaders: CustomHeaders(token: options.headers), timeout: options.timeoutSeconds),
      clientId: "client", redirectUrl: "com.example:/callback", refreshToken: "refresh-token")
    core.refresh(request, reply: probe.settle)
    platform.refreshes.last!.done(.success("refreshed"))
  }

  // The process is gone with its sessions: nothing from the old platform reaches the new core.
  func processDeath() {
    ignoredBefore += core.ignoredEvents
    platform = FakePlatform()
    watch(platform)
    core = AppAuthCore(platform: platform)
    finished = 0
    launchByState.removeAll()
    launchOptions.removeAll()
    heldDiscoveries.removeAll()
  }

  // The old module is invalidated, and its sessions go with it.
  func reload() {
    core.invalidate()
    processDeath()
  }

  private func watch(_ platform: FakePlatform) {
    platform.onExchange = { [unowned self] exchange in
      let used = CallOptions(headers: exchange.connection.headers, timeoutSeconds: exchange.connection.timeout)
      let expected = exchange.delivery.launchState.flatMap { launchOptions[$0] }
      exchanges.append(ExchangeRecord(code: exchangedCode(exchange.delivery), used: used, expected: expected))
    }
  }

  private func authorizeRequest(_ issuer: String, _ skipCodeExchange: Bool, _ options: CallOptions) -> AuthorizeRequest {
    AuthorizeRequest(
      issuer: issuer,
      connection: Connection(
        customHeaders: CustomHeaders(authorize: ["X-Discovery": "yes"], token: options.headers), timeout: options.timeoutSeconds),
      clientId: "client", redirectUrl: "com.example:/callback", scopes: ["openid"],
      additionalParameters: ["audience": "api", "prompt": "login"], skipCodeExchange: skipCodeExchange, iosCustomBrowser: "safari")
  }

  private func logoutRequest(_ issuer: String) -> LogoutRequest {
    LogoutRequest(issuer: issuer, idToken: "id-token", postLogoutRedirectUrl: "com.example:/logout", iosCustomBrowser: "safari")
  }
}
