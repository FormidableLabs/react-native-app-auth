import Foundation

// The result maps each spec method resolves with, built from plain fields the adapter copies out of
// AppAuth's objects, so they run in `swift test`. They follow the 10.0 column of
// test-fixtures/result-shapes.json: an absent value omits its key, `scopes` is always a list,
// parameter maps are always present and flat (string to string), and every value is a string, a
// list or a map: no NSNull, NSURL or NSDate reaches the bridge.

/// The fields of an `OIDTokenResponse`.
public struct TokenFields {
  public var accessToken: String?
  public var accessTokenExpirationDate: Date?
  public var idToken: String?
  public var refreshToken: String?
  public var tokenType: String?
  public var additionalParameters: [String: Any]?

  public init(
    accessToken: String? = nil, accessTokenExpirationDate: Date? = nil, idToken: String? = nil, refreshToken: String? = nil,
    tokenType: String? = nil, additionalParameters: [String: Any]? = nil
  ) {
    self.accessToken = accessToken
    self.accessTokenExpirationDate = accessTokenExpirationDate
    self.idToken = idToken
    self.refreshToken = refreshToken
    self.tokenType = tokenType
    self.additionalParameters = additionalParameters
  }
}

/// The fields of an `OIDAuthorizationResponse` and of the request it answers.
public struct AuthorizationFields {
  public var authorizationCode: String?
  public var state: String?
  public var scope: String?
  public var accessToken: String?
  public var accessTokenExpirationDate: Date?
  public var idToken: String?
  public var tokenType: String?
  public var additionalParameters: [String: Any]?
  public var codeVerifier: String?
  public var nonce: String?

  public init(
    authorizationCode: String? = nil, state: String? = nil, scope: String? = nil, accessToken: String? = nil,
    accessTokenExpirationDate: Date? = nil, idToken: String? = nil, tokenType: String? = nil,
    additionalParameters: [String: Any]? = nil, codeVerifier: String? = nil, nonce: String? = nil
  ) {
    self.authorizationCode = authorizationCode
    self.state = state
    self.scope = scope
    self.accessToken = accessToken
    self.accessTokenExpirationDate = accessTokenExpirationDate
    self.idToken = idToken
    self.tokenType = tokenType
    self.additionalParameters = additionalParameters
    self.codeVerifier = codeVerifier
    self.nonce = nonce
  }
}

/// The fields of an `OIDRegistrationResponse`. AppAuth turns the epoch seconds into dates.
public struct RegistrationFields {
  public var clientId: String?
  public var clientIdIssuedAt: Date?
  public var clientSecret: String?
  public var clientSecretExpiresAt: Date?
  public var registrationAccessToken: String?
  public var registrationClientUri: String?
  public var tokenEndpointAuthMethod: String?
  public var additionalParameters: [String: Any]?

  public init(
    clientId: String? = nil, clientIdIssuedAt: Date? = nil, clientSecret: String? = nil, clientSecretExpiresAt: Date? = nil,
    registrationAccessToken: String? = nil, registrationClientUri: String? = nil, tokenEndpointAuthMethod: String? = nil,
    additionalParameters: [String: Any]? = nil
  ) {
    self.clientId = clientId
    self.clientIdIssuedAt = clientIdIssuedAt
    self.clientSecret = clientSecret
    self.clientSecretExpiresAt = clientSecretExpiresAt
    self.registrationAccessToken = registrationAccessToken
    self.registrationClientUri = registrationClientUri
    self.tokenEndpointAuthMethod = tokenEndpointAuthMethod
    self.additionalParameters = additionalParameters
  }
}

/// The fields of an `OIDEndSessionResponse` and of its request.
public struct EndSessionFields {
  public var state: String?
  public var idTokenHint: String?
  public var postLogoutRedirectUri: String?

  public init(state: String? = nil, idTokenHint: String? = nil, postLogoutRedirectUri: String? = nil) {
    self.state = state
    self.idTokenHint = idTokenHint
    self.postLogoutRedirectUri = postLogoutRedirectUri
  }
}

public enum ResultMaps {
  /// `authorize` with the code exchanged: result-shapes "authorize(full exchange)".
  public static func authorizeTokens(_ token: TokenFields, _ authorization: AuthorizationFields) -> [String: Any] {
    var map: [String: Any] = [:]
    map["accessToken"] = token.accessToken
    map["accessTokenExpirationDate"] = token.accessTokenExpirationDate.map(format)
    map["authorizeAdditionalParameters"] = flat(authorization.additionalParameters)
    map["tokenAdditionalParameters"] = flat(token.additionalParameters)
    map["idToken"] = token.idToken
    map["refreshToken"] = token.refreshToken
    map["tokenType"] = token.tokenType
    map["scopes"] = scopes(authorization.scope)
    return map
  }

  /// `authorize` with skipCodeExchange: result-shapes "authorize(skipCodeExchange)" (V1, V2).
  public static func authorizeCode(_ authorization: AuthorizationFields) -> [String: Any] {
    var map: [String: Any] = [:]
    map["authorizationCode"] = authorization.authorizationCode
    map["state"] = authorization.state
    map["scopes"] = scopes(authorization.scope)
    map["additionalParameters"] = flat(authorization.additionalParameters)
    if let verifier = authorization.codeVerifier, !verifier.isEmpty { map["codeVerifier"] = verifier }
    if let nonce = authorization.nonce, !nonce.isEmpty { map["nonce"] = nonce }
    map["accessToken"] = authorization.accessToken
    map["accessTokenExpirationDate"] = authorization.accessTokenExpirationDate.map(format)
    map["idToken"] = authorization.idToken
    map["tokenType"] = authorization.tokenType
    return map
  }

  /// `refresh`: no scopes; callers keep the ones they had.
  public static func refresh(_ token: TokenFields) -> [String: Any] {
    var map: [String: Any] = [:]
    map["accessToken"] = token.accessToken
    map["accessTokenExpirationDate"] = token.accessTokenExpirationDate.map(format)
    map["additionalParameters"] = flat(token.additionalParameters)
    map["idToken"] = token.idToken
    map["refreshToken"] = token.refreshToken
    map["tokenType"] = token.tokenType
    return map
  }

  /// `registerClient`. A secret that never expires (`client_secret_expires_at` 0) has no date.
  public static func register(_ registration: RegistrationFields) -> [String: Any] {
    var map: [String: Any] = [:]
    map["clientId"] = registration.clientId
    map["additionalParameters"] = flat(registration.additionalParameters)
    map["clientIdIssuedAt"] = registration.clientIdIssuedAt.map(format)
    map["clientSecret"] = registration.clientSecret
    map["clientSecretExpiresAt"] = registration.clientSecretExpiresAt.flatMap { $0.timeIntervalSince1970 == 0 ? nil : format($0) }
    map["registrationAccessToken"] = registration.registrationAccessToken
    map["registrationClientUri"] = registration.registrationClientUri
    map["tokenEndpointAuthMethod"] = registration.tokenEndpointAuthMethod
    return map
  }

  /// `logout`; both request fields are optional (V10).
  public static func endSession(_ endSession: EndSessionFields) -> [String: Any] {
    var map: [String: Any] = [:]
    map["state"] = endSession.state
    map["idTokenHint"] = endSession.idTokenHint
    map["postLogoutRedirectUri"] = endSession.postLogoutRedirectUri
    return map
  }

  /// The scope string split on single spaces, as both platforms did in 9.x, without the trailing
  /// empty entries Android's split drops.
  public static func scopes(_ scope: String?) -> [String] {
    guard let scope, !scope.isEmpty else { return [] }
    var parts = scope.components(separatedBy: " ")
    while parts.last?.isEmpty == true { parts.removeLast() }
    return parts
  }

  /// `yyyy-MM-dd'T'HH:mm:ss'Z'` in UTC, the format both platforms use.
  public static func format(_ date: Date) -> String {
    let formatter = DateFormatter()
    formatter.locale = Locale(identifier: "en_US_POSIX")
    formatter.timeZone = TimeZone(identifier: "UTC")
    formatter.dateFormat = "yyyy-MM-dd'T'HH:mm:ss'Z'"
    return formatter.string(from: date)
  }

  /// AppAuth keeps the JSON values of unknown response fields as they were parsed. Strings stay as
  /// they are, numbers and booleans become their JSON text, objects and arrays their JSON (Android
  /// keeps them as JSON text too), and null is dropped.
  public static func flat(_ parameters: [String: Any]?) -> [String: String] {
    var map: [String: String] = [:]
    for (key, value) in parameters ?? [:] {
      if let text = text(value) { map[key] = text }
    }
    return map
  }

  private static func text(_ value: Any) -> String? {
    switch value {
    case let string as String:
      return string
    case is NSNull:
      return nil
    case let number as NSNumber:
      if CFGetTypeID(number) == CFBooleanGetTypeID() { return number.boolValue ? "true" : "false" }
      return number.stringValue
    case let url as URL:
      return url.absoluteString
    default:
      if JSONSerialization.isValidJSONObject(value),
        let data = try? JSONSerialization.data(withJSONObject: value, options: [.sortedKeys, .withoutEscapingSlashes])
      {
        return String(data: data, encoding: .utf8)
      }
      return String(describing: value)
    }
  }
}
