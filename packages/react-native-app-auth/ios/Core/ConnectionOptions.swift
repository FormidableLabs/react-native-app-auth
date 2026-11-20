import Foundation

/// The endpoints a call talks to, each with its own `customHeaders` entry.
public enum Endpoint {
  case authorize
  case token
  case register
}

/// How one call's HTTP requests are made: its headers, its timeout, and whether plain `http://` is
/// allowed. Built per call from that call's request and never shared (I6); the adapter turns it
/// into that call's own URLSession.
public struct ConnectionOptions: Equatable {
  /// The iOS default when a request has no `connectionTimeoutSeconds` (60 s, as in 9.x).
  public static let defaultTimeout: TimeInterval = 60

  /// No headers and the default timeout, for logout, whose request carries neither.
  public static func logout(allowInsecureHttp: Bool) -> ConnectionOptions {
    ConnectionOptions(headers: [:], timeout: defaultTimeout, allowInsecureHttp: allowInsecureHttp)
  }

  public let headers: [String: String]
  public let timeout: TimeInterval
  public let allowInsecureHttp: Bool

  public init(headers: [String: String], timeout: TimeInterval, allowInsecureHttp: Bool = false) {
    self.headers = headers
    self.timeout = timeout
    self.allowInsecureHttp = allowInsecureHttp
  }

  /// `additionalHeaders` go on every request of the call, then the endpoint's `customHeaders` entry,
  /// which wins for a header named in both.
  public static func of(_ endpoint: Endpoint?, _ connection: Connection) -> ConnectionOptions {
    let perEndpoint: [String: String]?
    switch endpoint {
    case .authorize: perEndpoint = connection.customHeaders?.authorize
    case .token: perEndpoint = connection.customHeaders?.token
    case .register: perEndpoint = connection.customHeaders?.register
    case nil: perEndpoint = nil
    }
    let headers = (connection.additionalHeaders ?? [:]).merging(perEndpoint ?? [:]) { _, endpointValue in endpointValue }
    return ConnectionOptions(
      headers: headers, timeout: connection.timeout, allowInsecureHttp: connection.dangerouslyAllowInsecureHttpRequests)
  }
}
