import Foundation

// The result maps each spec method resolves with, built from plain fields the adapter copies out of
// AppAuth's objects, so they run in `swift test`. They follow the 10.0 column of
// test-fixtures/result-shapes.json: an absent value omits its key, `scopes` is always a list,
// parameter maps are always present and flat (string to string), and every value is a string, a
// list or a map: no NSNull, NSURL or NSDate reaches the bridge.

/// The fields of an `OIDTokenResponse`.
struct TokenFields {
  var accessToken: String?
  var accessTokenExpirationDate: Date?
  var idToken: String?
  var refreshToken: String?
  var tokenType: String?
  var additionalParameters: [String: Any]?

  init(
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

extension ResultMaps {
  /// The rejection for a token reply whose `access_token` is no non-empty string, whose
  /// `refresh_token` is no string, whose `id_token` is present and no non-empty string, or whose
  /// `token_type` is neither a string nor null
  /// (test-fixtures/token-replies.json). AppAuth-iOS keeps such a non-string value in the additional
  /// parameters and leaves the field empty. The message holds nothing of the reply.
  static func tokenReplyFailure(_ fields: TokenFields, code: String) -> Failure? {
    let extra = fields.additionalParameters ?? [:]
    let field: String
    if fields.accessToken?.isEmpty ?? true {
      field = "access_token"
    } else if extra["refresh_token"] != nil {
      field = "refresh_token"
    } else if fields.idToken?.isEmpty == true || extra["id_token"] != nil {
      field = "id_token"
    } else if extra["token_type"] != nil {
      field = "token_type"
    } else {
      return nil
    }
    return Failure(code: code, message: "The token response has no valid \(field)")
  }
}

extension ResultMaps {
  /// The rejection for a registration reply without a non-empty string `client_id`
  /// (test-fixtures/registration-replies.json). AppAuth-iOS checks the required pairs itself, but
  /// accepts a reply without `client_id`. The message holds nothing of the reply.
  static func registrationFailure(_ fields: RegistrationFields) -> Failure? {
    guard fields.clientId?.isEmpty ?? true else { return nil }
    return Failure(code: ErrorMapping.registrationFailed, message: "The registration response has no valid client_id")
  }
}

extension TokenFields {
  /// The token reply rule both platforms follow (test-fixtures/token-replies.json). AppAuth-iOS keeps
  /// a `token_type` that is no string, and an `expires_in` that is no number, in the additional
  /// parameters. A missing, null or empty token type reads as "Bearer" (RFC 6750), and another
  /// non-string one stays for `ResultMaps.tokenReplyFailure`; a numeric-string
  /// `expires_in` gives the date from `now`; neither key stays in the additional parameters. A null
  /// or empty `refresh_token` counts as absent.
  func readingReply(at now: Date = Date()) -> TokenFields {
    var fields = self
    var extra = additionalParameters ?? [:]
    if fields.refreshToken?.isEmpty == true { fields.refreshToken = nil }
    if extra["refresh_token"] is NSNull { extra.removeValue(forKey: "refresh_token") }
    if fields.tokenType?.isEmpty ?? true {
      fields.tokenType = "Bearer"
      if extra["token_type"] is NSNull { extra.removeValue(forKey: "token_type") }
    }
    if let raw = extra.removeValue(forKey: "expires_in"), fields.accessTokenExpirationDate == nil,
      let text = (raw as? String)?.trimmingCharacters(in: .whitespacesAndNewlines),
      text.range(of: #"^[+-]?(\d+\.?\d*|\.\d+)([eE][+-]?\d+)?$"#, options: .regularExpression) != nil,
      let seconds = Double(text), seconds.isFinite
    {
      fields.accessTokenExpirationDate = now.addingTimeInterval(seconds.rounded(.towardZero))
    }
    fields.additionalParameters = additionalParameters == nil && extra.isEmpty ? nil : extra
    return fields
  }
}

/// The fields of an `OIDAuthorizationResponse` and of the request it answers.
struct AuthorizationFields {
  var authorizationCode: String?
  var state: String?
  var scope: String?
  var accessToken: String?
  var accessTokenExpirationDate: Date?
  var idToken: String?
  var tokenType: String?
  var additionalParameters: [String: Any]?
  var codeVerifier: String?
  var nonce: String?

  init(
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
struct RegistrationFields {
  var clientId: String?
  var clientIdIssuedAt: Date?
  var clientSecret: String?
  var clientSecretExpiresAt: Date?
  var registrationAccessToken: String?
  var registrationClientUri: String?
  var tokenEndpointAuthMethod: String?
  var additionalParameters: [String: Any]?

  init(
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
struct EndSessionFields {
  var state: String?
  var idTokenHint: String?
  var postLogoutRedirectUri: String?
  /// The redirect's other query parameters. AppAuth-iOS does not check them for `error`.
  var additionalParameters: [String: String]

  init(
    state: String? = nil, idTokenHint: String? = nil, postLogoutRedirectUri: String? = nil,
    additionalParameters: [String: String] = [:]
  ) {
    self.state = state
    self.idTokenHint = idTokenHint
    self.postLogoutRedirectUri = postLogoutRedirectUri
    self.additionalParameters = additionalParameters
  }
}

enum ResultMaps {
  /// `authorize` with the code exchanged: result-shapes "authorize(full exchange)".
  static func authorizeTokens(_ token: TokenFields, _ authorization: AuthorizationFields) -> [String: Any] {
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
  static func authorizeCode(_ authorization: AuthorizationFields) -> [String: Any] {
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
  static func refresh(_ token: TokenFields) -> [String: Any] {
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
  static func register(_ registration: RegistrationFields) -> [String: Any] {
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
  static func endSession(_ endSession: EndSessionFields) -> [String: Any] {
    var map: [String: Any] = [:]
    map["state"] = endSession.state
    map["idTokenHint"] = endSession.idTokenHint
    map["postLogoutRedirectUri"] = endSession.postLogoutRedirectUri
    return map
  }

  /// The scope string split on single spaces, as both platforms did in 9.x, without the trailing
  /// empty entries Android's split drops.
  static func scopes(_ scope: String?) -> [String] {
    guard let scope, !scope.isEmpty else { return [] }
    var parts = scope.components(separatedBy: " ")
    while parts.last?.isEmpty == true { parts.removeLast() }
    return parts
  }

  /// `yyyy-MM-dd'T'HH:mm:ss'Z'` in UTC, the format both platforms use.
  static func format(_ date: Date) -> String {
    let formatter = DateFormatter()
    formatter.locale = Locale(identifier: "en_US_POSIX")
    formatter.timeZone = TimeZone(identifier: "UTC")
    formatter.dateFormat = "yyyy-MM-dd'T'HH:mm:ss'Z'"
    return formatter.string(from: date)
  }

  /// AppAuth keeps the JSON values of unknown response fields as they were parsed. Strings stay as
  /// they are, numbers and booleans become their JSON text, objects and arrays their JSON (Android
  /// keeps them as JSON text too), and null is dropped.
  static func flat(_ parameters: [String: Any]?) -> [String: String] {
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
