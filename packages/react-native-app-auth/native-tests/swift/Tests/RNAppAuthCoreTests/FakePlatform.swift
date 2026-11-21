import Foundation
@testable import RNAppAuthCore

/// A `Platform` that records every call with the options it received and leaves each callback for
/// the test to run, so a test decides when and in which order results arrive.
@MainActor
final class FakePlatform: Platform {
  struct Discovery {
    let issuer: String
    let connection: ConnectionOptions
  }

  struct Launch {
    let kind: FlowKind
    let configuration: ServiceConfig
    /// The authorize request it was launched for; nil for logout.
    var request: AuthorizeRequest? = nil
    let shouldLaunch: (String?) -> Bool
    let done: (LaunchOutcome) -> Void
    let deliver: (Delivery) -> Void
  }

  struct Exchange {
    let delivery: Delivery
    let connection: ConnectionOptions
    let client: ClientAuthentication
    let done: (Settlement) -> Void
  }

  struct Network {
    let configuration: ServiceConfig
    let connection: ConnectionOptions
    let done: (Settlement) -> Void
  }

  /// The policy the next discovery reports.
  var discoveredPolicy = IssuerPolicy.none
  /// The end-session endpoint the next discovery reports.
  var discoveredEndSessionEndpoint: String? = "https://issuer.example/logout"
  /// When set, discovery fails with it.
  var discoveryFailure: Failure?
  /// When true, discovery waits for the test to call `pendingDiscoveries`.
  var deferDiscovery = false
  /// When set, explicit endpoints are rejected with it.
  var configurationError: String?

  private(set) var discoveries: [Discovery] = []
  private(set) var pendingDiscoveries: [() -> Void] = []
  private(set) var explicitConfigurations: [ServiceConfigurationRequest] = []
  private(set) var launches: [Launch] = []
  private(set) var authorizeRequests: [AuthorizeRequest] = []
  private(set) var logoutRequests: [LogoutRequest] = []
  private(set) var closedSessions: [String] = []
  private(set) var exchanges: [Exchange] = []
  private(set) var refreshes: [Network] = []
  private(set) var registrations: [Network] = []
  private(set) var begunWork: [String] = []
  private(set) var endedWork: [Int] = []
  private(set) var warnings: [String] = []

  var onExchange: ((Exchange) -> Void)?

  func configuration(from endpoints: ServiceConfigurationRequest, issuer: String?) throws -> ServiceConfig {
    explicitConfigurations.append(endpoints)
    if let configurationError { throw ConfigurationError(configurationError) }
    return ServiceConfig(issuerPolicy: .none, endSessionEndpoint: endpoints.endSessionEndpoint, native: endpoints)
  }

  func fetchConfiguration(issuer: String, connection: ConnectionOptions, done: @escaping (ConfigurationResult) -> Void) {
    discoveries.append(Discovery(issuer: issuer, connection: connection))
    let result: ConfigurationResult =
      discoveryFailure.map { .failed($0) } ?? .found(ServiceConfig(issuerPolicy: discoveredPolicy, endSessionEndpoint: discoveredEndSessionEndpoint, native: issuer))
    if deferDiscovery {
      pendingDiscoveries.append { done(result) }
    } else {
      done(result)
    }
  }

  func runPendingDiscoveries() {
    let pending = pendingDiscoveries
    pendingDiscoveries.removeAll()
    pending.forEach { $0() }
  }

  func launchAuthorization(
    _ configuration: ServiceConfig, request: AuthorizeRequest, shouldLaunch: @escaping (String?) -> Bool,
    done: @escaping (LaunchOutcome) -> Void, deliver: @escaping (Delivery) -> Void
  ) {
    authorizeRequests.append(request)
    launches.append(
      Launch(kind: .authorize, configuration: configuration, request: request, shouldLaunch: shouldLaunch, done: done, deliver: deliver))
  }

  func launchEndSession(
    _ configuration: ServiceConfig, request: LogoutRequest, shouldLaunch: @escaping (String?) -> Bool,
    done: @escaping (LaunchOutcome) -> Void, deliver: @escaping (Delivery) -> Void
  ) {
    logoutRequests.append(request)
    launches.append(Launch(kind: .logout, configuration: configuration, shouldLaunch: shouldLaunch, done: done, deliver: deliver))
  }

  func closeSession(state: String) {
    closedSessions.append(state)
  }

  func exchangeCode(
    _ delivery: Delivery, connection: ConnectionOptions, client: ClientAuthentication,
    done: @escaping (Settlement) -> Void
  ) {
    let exchange = Exchange(delivery: delivery, connection: connection, client: client, done: done)
    exchanges.append(exchange)
    onExchange?(exchange)
  }

  func refresh(
    _ configuration: ServiceConfig, request: RefreshRequest, connection: ConnectionOptions,
    done: @escaping (Settlement) -> Void
  ) {
    refreshes.append(Network(configuration: configuration, connection: connection, done: done))
  }

  func register(
    _ configuration: ServiceConfig, request: RegisterRequest, connection: ConnectionOptions,
    done: @escaping (Settlement) -> Void
  ) {
    registrations.append(Network(configuration: configuration, connection: connection, done: done))
  }

  func beginBackgroundWork(_ name: String) -> Int {
    begunWork.append(name)
    return begunWork.count
  }

  func endBackgroundWork(_ id: Int) {
    endedWork.append(id)
  }

  func warn(_ message: String) {
    warnings.append(message)
  }
}
