import Foundation

/// A provider's endpoints as the platform built them (`native` is AppAuth's configuration object),
/// with the issuer policy the RFC 9207 check applies to authorize flows that use it.
struct ServiceConfig {
  let issuerPolicy: IssuerPolicy
  /// The page an authorize opens in the browser.
  let authorizationEndpoint: String?
  /// What a logout needs; nil when the app or the discovery document gave none.
  let endSessionEndpoint: String?
  /// The discovery document's `revocation_endpoint` when it is a non-empty string.
  let revocationEndpoint: String?
  let native: Any

  init(
    issuerPolicy: IssuerPolicy, authorizationEndpoint: String?, endSessionEndpoint: String?, revocationEndpoint: String? = nil,
    native: Any
  ) {
    self.issuerPolicy = issuerPolicy
    self.authorizationEndpoint = authorizationEndpoint
    self.endSessionEndpoint = endSessionEndpoint
    self.revocationEndpoint = revocationEndpoint
    self.native = native
  }
}

enum ConfigurationResult {
  case found(ServiceConfig)
  case failed(Failure)
}

/// How a launch went, reported once per launch.
enum LaunchOutcome {
  /// The session is showing; its result will follow through `deliver`.
  case presented
  case failed(LaunchFailure)
  /// The flow was settled (cancelled) before the session opened, so it was not opened.
  case skipped
}

/// Endpoints the app passed that cannot be used. Rejected as `configuration_error`.
struct ConfigurationError: Error {
  let message: String

  init(_ message: String) { self.message = message }
}

/// What the core needs from UIKit and AppAuth, as plain values and closures. Main actor only:
/// every method is called on the main queue, and every callback must arrive there. Every method
/// reports through its callback, also when it fails.
@MainActor
protocol Platform: AnyObject {
  /// False where `iosCustomBrowser` is ignored and every flow stays in an in-app sheet (Mac Catalyst).
  var opensCustomBrowsers: Bool { get }

  /// Endpoints passed by the app.
  func configuration(from endpoints: ServiceConfigurationRequest, issuer: String?) throws -> ServiceConfig

  /// OpenID discovery for `issuer`.
  func fetchConfiguration(issuer: String, connection: ConnectionOptions, done: @escaping (ConfigurationResult) -> Void)

  /// Opens the session for an authorization request. Right before it does, it calls `shouldLaunch`
  /// with the `state` of the request it built; false means the flow no longer wants the session, and
  /// `done` gets `.skipped`. `done` reports whether the session showing; every result the session
  /// produces afterwards goes to `deliver`, addressed to this launch's `state`.
  func launchAuthorization(
    _ configuration: ServiceConfig, request: AuthorizeRequest, shouldLaunch: @escaping (String?) -> Bool,
    done: @escaping (LaunchOutcome) -> Void, deliver: @escaping (Delivery) -> Void)

  func launchEndSession(
    _ configuration: ServiceConfig, request: LogoutRequest, shouldLaunch: @escaping (String?) -> Bool,
    done: @escaping (LaunchOutcome) -> Void, deliver: @escaping (Delivery) -> Void)

  /// Closes the session of the launch whose request carries `state`, if it is still open. Its
  /// result, if it reports one, arrives for a settled flow and is ignored.
  func closeSession(state: String)

  /// Exchanges the code of `delivery` (a successful authorization response) with the authorization
  /// response itself, so AppAuth checks the ID token against the request. `client` is the
  /// authorize request's client authentication.
  func exchangeCode(
    _ delivery: Delivery, connection: ConnectionOptions, client: ClientAuthentication,
    done: @escaping (Settlement) -> Void)

  func refresh(
    _ configuration: ServiceConfig, request: RefreshRequest, connection: ConnectionOptions,
    done: @escaping (Settlement) -> Void)

  func register(
    _ configuration: ServiceConfig, request: RegisterRequest, connection: ConnectionOptions,
    done: @escaping (Settlement) -> Void)

  /// Posts the RFC 7009 request to `endpoint` on a session made for this call (`Revocation.post`).
  func revoke(endpoint: String, request: RevokeRequest, connection: ConnectionOptions, done: @escaping (Settlement) -> Void)

  /// Asks for time to finish one network call in the background; returns its id.
  func beginBackgroundWork(_ name: String) -> Int

  /// Ends the background work `id`. Ending work twice, or work the system already expired, is a
  /// no-op.
  func endBackgroundWork(_ id: Int)

  /// Logs a warning for the app developer.
  func warn(_ message: String)

  /// Runs `work` on a later turn of the main queue, after the events already queued there.
  func afterMainTurn(_ work: @escaping @MainActor () -> Void)
}
