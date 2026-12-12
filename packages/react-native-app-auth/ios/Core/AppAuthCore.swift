import Foundation

/// What the TurboModule does, without UIKit, AppAuth or React Native types: each spec method takes
/// its parsed request and a reply. Interactive flows go through the `FlowCoordinator`; everything a
/// call needs (its configuration, its headers and timeout, its issuer policy) comes from its own
/// request and travels with it, so no call can change another (I6). There is no shared state
/// besides the coordinator: no discovery cache (prefetch is Android-only) and no session or
/// background task held by the module.
///
/// Each launch's session reports to the core that launched it. After `invalidate` (a JS reload) the
/// core ignores every callback, so a late result of an old session never reaches the next module.
///
/// Thread confinement: main actor only.
@MainActor
final class AppAuthCore {
  typealias Reply = (Settlement) -> Void

  /// A flow's per-call data: where it settles, its exchange options and client authentication, and
  /// how it opens its session.
  final class Call {
    let reply: Reply
    let exchange: ConnectionOptions?
    let client: ClientAuthentication
    let launch: (Flow<Call>) -> Void
    /// The flow opens another app (`iosCustomBrowser`) and its redirect comes back through the
    /// AppDelegate or the scene, so the app becoming active again can end it.
    let leavesApp: Bool

    init(
      reply: @escaping Reply, exchange: ConnectionOptions?, client: ClientAuthentication, leavesApp: Bool,
      launch: @escaping (Flow<Call>) -> Void
    ) {
      self.reply = reply
      self.exchange = exchange
      self.client = client
      self.leavesApp = leavesApp
      self.launch = launch
    }
  }

  private let platform: Platform
  private let coordinator = FlowCoordinator<Call>()
  private var backgroundWork: Set<Int> = []
  private var invalidated = false
  /// The launch `state` of the browser flow that was waiting when the app went to the background.
  private var leftForBrowser: String?

  init(platform: Platform) {
    self.platform = platform
  }

  var flowState: FlowState { coordinator.state }
  var ignoredEvents: Int { coordinator.ignoredEvents }

  /// Whether background work is open, for tests.
  var openBackgroundWork: Int { backgroundWork.count }

  // Refresh and register discover with the call's additional headers, timeout and http rule; their
  // endpoint's customHeaders group goes only on the POST.
  func register(_ request: RegisterRequest, reply: @escaping Reply) {
    let connection = ConnectionOptions.of(.register, request.connection)
    let discovery = ConnectionOptions.of(nil, request.connection)
    network("register", reply) { [weak self] done in
      self?.configuration(request.issuer, request.serviceConfiguration, discovery) { result in
        switch result {
        case .failed(let failure):
          done(.rejected(failure))
        case .found(let configuration):
          self?.platform.register(configuration, request: request, connection: connection, done: done)
        }
      }
    }
  }

  func refresh(_ request: RefreshRequest, reply: @escaping Reply) {
    let connection = ConnectionOptions.of(.token, request.connection)
    let discovery = ConnectionOptions.of(nil, request.connection)
    network("refresh", reply) { [weak self] done in
      self?.configuration(request.issuer, request.serviceConfiguration, discovery) { result in
        switch result {
        case .failed(let failure):
          done(.rejected(failure))
        case .found(let configuration):
          self?.platform.refresh(configuration, request: request, connection: connection, done: done)
        }
      }
    }
  }

  /// RFC 7009 revocation, with no flow slot. An explicit endpoint is used as it is; otherwise the
  /// discovery document's `revocation_endpoint`. No headers: the request carries none.
  func revoke(_ request: RevokeRequest, reply: @escaping Reply) {
    let connection = ConnectionOptions(
      headers: [:], timeout: request.timeout, allowInsecureHttp: request.dangerouslyAllowInsecureHttpRequests)
    network("revoke", reply) { [weak self] done in
      guard let self else { return }
      if let explicit = request.revocationEndpoint {
        self.platform.revoke(endpoint: explicit, request: request, connection: connection, done: done)
        return
      }
      guard let issuer = request.issuer else {
        done(.rejected(Failure(code: ErrorCode.configurationError, message: "Pass an issuer or a revocationEndpoint")))
        return
      }
      self.platform.fetchConfiguration(issuer: issuer, connection: connection) { [weak self] result in
        guard let self, !self.invalidated else { return }
        switch result {
        case .failed(let failure):
          done(.rejected(failure))
        case .found(let configuration):
          guard let endpoint = configuration.revocationEndpoint else {
            done(.rejected(Failure(code: ErrorMapping.serviceConfigurationFetchError, message: Self.noRevocationEndpoint)))
            return
          }
          self.platform.revoke(endpoint: endpoint, request: request, connection: connection, done: done)
        }
      }
    }
  }

  func authorize(_ request: AuthorizeRequest, reply: @escaping Reply) {
    let exchange = ConnectionOptions.of(.token, request.connection)
    let discovery = ConnectionOptions.of(.authorize, request.connection)
    let client = ClientAuthentication(secret: request.clientSecret, method: request.clientAuthMethod)
    let leavesApp = leavesApp(request.iosCustomBrowser, request.redirectUrl)
    start(.authorize, request.skipCodeExchange, reply, exchange, client, leavesApp) { [weak self] flow in
      self?.configuration(request.issuer, request.serviceConfiguration, discovery) { result in
        let secure = BrowserEndpoints.require(
          result, \.authorizationEndpoint, name: "authorizationEndpoint",
          allowInsecureHttp: request.connection.dangerouslyAllowInsecureHttpRequests)
        self?.launch(flow, secure) { platform, configuration, shouldLaunch, done, deliver in
          platform.launchAuthorization(
            configuration, request: request, shouldLaunch: shouldLaunch, done: done, deliver: deliver)
        }
      }
    }
  }

  func logout(_ request: LogoutRequest, reply: @escaping Reply) {
    // 9.x sent no headers for logout and used the default timeout; the request carries neither.
    let discovery = ConnectionOptions.logout(allowInsecureHttp: request.dangerouslyAllowInsecureHttpRequests)
    let leavesApp = leavesApp(request.iosCustomBrowser, request.postLogoutRedirectUrl)
    start(.logout, false, reply, nil, .none, leavesApp) { [weak self] flow in
      self?.configuration(request.issuer, request.serviceConfiguration, discovery) { result in
        let secure = BrowserEndpoints.require(
          Self.requireEndSession(result), \.endSessionEndpoint, name: "endSessionEndpoint",
          allowInsecureHttp: request.dangerouslyAllowInsecureHttpRequests)
        self?.launch(flow, secure) { platform, configuration, shouldLaunch, done, deliver in
          platform.launchEndSession(configuration, request: request, shouldLaunch: shouldLaunch, done: done, deliver: deliver)
        }
      }
    }
  }

  /// `resumePendingAuthorize()`: nothing survives a process death on iOS, so it resolves null.
  /// `RNAppAuth.mm` resolves null itself and never calls it; it keeps the shared flow fixture's
  /// resume rows running through the core.
  func resumePendingAuthorize(reply: Reply) {
    reply(coordinator.resume())
  }

  /// Resolves true when a launching or waiting flow was cancelled: its promise is settled
  /// first, then its session is closed, whose own result then arrives for a settled flow.
  func cancel(reply: Reply) {
    let result = coordinator.cancel()
    run(result.commands)
    // Only the cancelled flow's own session: a newer flow's launch may already be on its way.
    if result.cancelled, let state = result.state { platform.closeSession(state: state) }
    reply(.success(result.cancelled))
  }

  /// The `state` of the live launch when `url` may be addressed to it: a flow waits for its redirect
  /// and the URL carries exactly one `state` query item, equal to that flow's, or none. A URL with
  /// no `state` goes to the session, which takes it only when it is the flow's redirect URL (AppAuth
  /// compares scheme, host, port and path) and then rejects it: the provider's `error`, or a state
  /// mismatch. Otherwise nil, and the URL is not ours to handle: no flow waits, or the URL has another
  /// `state` or more than one, like another app's hand-off or the late redirect of an earlier
  /// sign-in. The query is read as form-urlencoded, as AppAuth's OIDURLQueryComponent reads it ('+' is
  /// a space, then percent-decoding), so a matching `state` passes AppAuth's own state check.
  func redirectTarget(for url: URL) -> String? {
    guard !invalidated, let flow = coordinator.liveFlow, flow.state == .awaitingRedirect,
      let expected = flow.expectedState
    else { return nil }
    // '+' becomes "%20", so the query stays validly percent-encoded and the setter cannot trap.
    var components = URLComponents(url: url, resolvingAgainstBaseURL: false)
    let query = components?.percentEncodedQuery?.replacingOccurrences(of: "+", with: "%20")
    components?.percentEncodedQuery = query
    let states = components?.queryItems?.filter { $0.name == "state" } ?? []
    guard states.isEmpty || (states.count == 1 && states[0].value == expected) else { return nil }
    return expected
  }

  /// The app went to the background. A custom-browser flow that waits for its redirect has most
  /// likely just opened the browser.
  func applicationDidEnterBackground() {
    guard !invalidated, let flow = coordinator.liveFlow, flow.state == .awaitingRedirect, flow.context.leavesApp else { return }
    leftForBrowser = flow.expectedState
  }

  /// The app is active again. In a scene app a redirect comes in before this (the bridge observes
  /// nothing without scenes); if none came for the flow that left for the browser by the next main-queue turn, the
  /// person came back without one, and the flow settles `user_cancelled`, as on Android.
  func applicationDidBecomeActive() {
    guard !invalidated, let state = leftForBrowser else { return }
    leftForBrowser = nil
    platform.afterMainTurn { [weak self] in self?.returnedWithoutRedirect(state) }
  }

  private func returnedWithoutRedirect(_ state: String) {
    guard !invalidated, let flow = coordinator.liveFlow, flow.state == .awaitingRedirect, flow.expectedState == state else { return }
    run(coordinator.deliver(Delivery(launchState: state, kind: flow.kind, outcome: .userCancelled(message: Self.returnedWithoutRedirect))))
    platform.closeSession(state: state)
  }

  static let returnedWithoutRedirect = "The app became active again without a redirect from the browser"

  /// Only a custom scheme: a universal link may reach the app after it becomes active.
  private func leavesApp(_ customBrowser: String?, _ redirectUrl: String) -> Bool {
    guard customBrowser != nil, platform.opensCustomBrowsers else { return false }
    let scheme = URLComponents(string: redirectUrl)?.scheme?.lowercased()
    return scheme != "http" && scheme != "https"
  }

  /// The module is going away (a JS reload): closes the live session, ends the background work
  /// of calls in flight, and settles nothing, because the promises went with the old JS. Every later
  /// callback is ignored.
  func invalidate() {
    guard !invalidated else { return }
    invalidated = true
    if let state = coordinator.liveFlow?.expectedState { platform.closeSession(state: state) }
    for id in backgroundWork { platform.endBackgroundWork(id) }
    backgroundWork.removeAll()
  }

  private func start(
    _ kind: FlowKind, _ skipCodeExchange: Bool, _ reply: @escaping Reply, _ exchange: ConnectionOptions?,
    _ client: ClientAuthentication, _ leavesApp: Bool, launch: @escaping (Flow<Call>) -> Void
  ) {
    guard !invalidated else { return }
    let call = Call(reply: reply, exchange: exchange, client: client, leavesApp: leavesApp, launch: launch)
    switch coordinator.start(kind: kind, skipCodeExchange: skipCodeExchange, context: call) {
    case .rejected(let failure):
      reply(.rejected(failure))
    case .started(_, let commands):
      run(commands)
    }
  }

  /// A logout needs an end-session endpoint; AppAuth asserts on its absence.
  private static func requireEndSession(_ result: ConfigurationResult) -> ConfigurationResult {
    guard case .found(let configuration) = result, configuration.endSessionEndpoint == nil else { return result }
    return .failed(Failure(code: ErrorCode.configurationError, message: noEndSessionEndpoint))
  }

  static let noEndSessionEndpoint = "The service configuration has no endSessionEndpoint"
  static let noRevocationEndpoint = "The openid config does not specify a revocation endpoint"

  private typealias Open = (
    Platform, ServiceConfig, @escaping (String?) -> Bool, @escaping (LaunchOutcome) -> Void, @escaping (Delivery) -> Void
  ) -> Void

  private func launch(_ flow: Flow<Call>, _ result: ConfigurationResult, open: Open) {
    guard !invalidated else { return }
    switch result {
    case .failed(let failure):
      run(coordinator.launchFailed(flow, failure: .rejected(failure)))
    case .found(let configuration):
      flow.issuerPolicy = configuration.issuerPolicy
      guard coordinator.isLaunching(flow) else { return }
      open(
        platform, configuration,
        { [weak self] state in
          guard let self, !self.invalidated else { return false }
          return self.coordinator.prepareLaunch(flow, expectedState: state)
        },
        { [weak self] outcome in
          guard let self, !self.invalidated else { return }
          switch outcome {
          case .presented: self.run(self.coordinator.presented(flow))
          case .failed(let failure): self.run(self.coordinator.launchFailed(flow, failure: failure))
          case .skipped: break
          }
        },
        { [weak self] delivery in
          guard let self, !self.invalidated else { return }
          self.run(self.coordinator.deliver(delivery))
        })
    }
  }

  /// Explicit endpoints win; otherwise discovery, fetched for this call with its own options.
  private func configuration(
    _ issuer: String?, _ explicit: ServiceConfigurationRequest?, _ connection: ConnectionOptions,
    _ done: @escaping (ConfigurationResult) -> Void
  ) {
    if let explicit {
      if let key = explicit.malformedEndpoint {
        done(.failed(Failure(code: ErrorCode.configurationError, message: "serviceConfiguration.\(key) is not a URL")))
        return
      }
      do {
        done(.found(try platform.configuration(from: explicit, issuer: issuer)))
      } catch let error as ConfigurationError {
        done(.failed(Failure(code: ErrorCode.configurationError, message: error.message)))
      } catch {
        done(.failed(Failure(code: ErrorCode.configurationError, message: "\(error)")))
      }
      return
    }
    guard let issuer else {
      done(.failed(Failure(code: ErrorCode.configurationError, message: "Pass an issuer or a serviceConfiguration")))
      return
    }
    platform.fetchConfiguration(issuer: issuer, connection: connection) { [weak self] result in
      guard let self, !self.invalidated else { return }
      done(result)
    }
  }

  /// One call with its own background work, which begins before discovery (as in 9.x), so a call
  /// started as the app goes to the background is not suspended mid-discovery, and ends when the
  /// call settles.
  private func network(
    _ name: String, _ reply: @escaping Reply, _ call: (@escaping (Settlement) -> Void) -> Void
  ) {
    guard !invalidated else { return }
    let work = platform.beginBackgroundWork(name)
    backgroundWork.insert(work)
    call { [weak self] settlement in
      guard let self, !self.invalidated else { return }
      self.endWork(work)
      reply(settlement)
    }
  }

  private func endWork(_ id: Int) {
    if backgroundWork.remove(id) != nil { platform.endBackgroundWork(id) }
  }

  private func run(_ commands: [FlowCommand<Call>]) {
    for command in commands {
      switch command {
      case .launch(let flow):
        flow.context.launch(flow)
      case .exchange(let flow, let delivery):
        exchange(flow, delivery)
      case .settle(let flow, let settlement):
        flow.context.reply(settlement)
      }
    }
  }

  private func exchange(_ flow: Flow<Call>, _ delivery: Delivery) {
    guard let connection = flow.context.exchange else { preconditionFailure("An authorize flow always has exchange options") }
    let work = platform.beginBackgroundWork("exchange")
    backgroundWork.insert(work)
    platform.exchangeCode(delivery, connection: connection, client: flow.context.client) { [weak self] settlement in
      guard let self, !self.invalidated else { return }
      self.endWork(work)
      self.run(self.coordinator.exchangeFinished(flow, settlement: settlement))
    }
  }
}

extension ServiceConfigurationRequest {
  /// The first endpoint that is not an absolute URL with a scheme and a host
  /// (test-fixtures/endpoint-urls.json). `URL(string:)` alone accepts a relative path, and from
  /// iOS 17 nearly any string.
  var malformedEndpoint: String? {
    let endpoints = [
      ("authorizationEndpoint", authorizationEndpoint), ("tokenEndpoint", tokenEndpoint),
      ("registrationEndpoint", registrationEndpoint), ("endSessionEndpoint", endSessionEndpoint),
    ]
    return endpoints.first { _, value in
      guard let value else { return false }
      guard let url = URL(string: value), url.scheme?.isEmpty == false, url.host?.isEmpty == false else { return true }
      return false
    }?.0
  }
}
