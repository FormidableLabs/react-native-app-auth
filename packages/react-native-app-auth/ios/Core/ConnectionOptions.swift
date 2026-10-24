import Foundation

/// The endpoints a call talks to, each with its own `customHeaders` entry.
public enum Endpoint {
  case authorize
  case token
  case register
}

/// How one call's HTTP requests are made: its headers and its timeout. Built per call from that
/// call's request and never shared (I6); the adapter turns it into that call's own URLSession.
public struct ConnectionOptions: Equatable {
  /// The iOS default when a request has no `connectionTimeoutSeconds` (60 s, as in 9.x).
  public static let defaultTimeout: TimeInterval = 60

  /// No headers and the default timeout, for logout, whose request carries neither.
  public static let none = ConnectionOptions(headers: [:], timeout: defaultTimeout)

  public let headers: [String: String]
  public let timeout: TimeInterval

  public init(headers: [String: String], timeout: TimeInterval) {
    self.headers = headers
    self.timeout = timeout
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
    return ConnectionOptions(headers: headers, timeout: connection.timeout)
  }
}
