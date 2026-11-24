import Foundation

/// A request field of the wrong type, or a required one that is missing. Rejected as
/// `configuration_error`.
struct RequestError: Error, Equatable, CustomStringConvertible {
  let message: String

  var description: String { message }

  var failure: Failure { Failure(code: ErrorCode.configurationError, message: message) }
}

/// Reads the request objects JS sends (src/requests.ts) into the structs in Requests.swift, by the
/// same rules as the Android parser:
///
/// - A missing key and a null value mean the same: the request contract's default. That is
///   nil for optional values, the JS default for flags, `"basic"` for `clientAuthMethod`, and the
///   iOS default of 60 s for `connectionTimeoutSeconds`.
/// - A value of the wrong type throws, naming the field, including a map or list entry that is not
///   a string. A null map entry is dropped. Nothing is coerced to absent.
/// - Keys that src/requests.ts types as required throw when they are missing. JS always sends them.
///   Authorize `scopes` is the exception: Android reads it as optional, so a missing list is empty.
enum RequestParser {
  static func parseAuthorize(_ request: [String: Any]) throws -> AuthorizeRequest {
    let fields = Fields(request)
    return AuthorizeRequest(
      issuer: try fields.optString("issuer"),
      serviceConfiguration: try fields.serviceConfiguration(),
      connection: try fields.connection(),
      clientId: try fields.string("clientId"),
      clientSecret: try fields.optString("clientSecret"),
      redirectUrl: try fields.string("redirectUrl"),
      scopes: try fields.optStringList("scopes") ?? [],
      additionalParameters: try fields.optStringMap("additionalParameters"),
      useNonce: try fields.flag("useNonce", true),
      usePKCE: try fields.flag("usePKCE", true),
      clientAuthMethod: try fields.optString("clientAuthMethod") ?? "basic",
      skipCodeExchange: try fields.flag("skipCodeExchange", false),
      iosCustomBrowser: try fields.optString("iosCustomBrowser"),
      iosPrefersEphemeralSession: try fields.flag("iosPrefersEphemeralSession", false))
  }

  static func parseRefresh(_ request: [String: Any]) throws -> RefreshRequest {
    let fields = Fields(request)
    _ = try fields.optString("iosCustomBrowser")
    return RefreshRequest(
      issuer: try fields.optString("issuer"),
      serviceConfiguration: try fields.serviceConfiguration(),
      connection: try fields.connection(),
      clientId: try fields.string("clientId"),
      clientSecret: try fields.optString("clientSecret"),
      redirectUrl: try fields.string("redirectUrl"),
      refreshToken: try fields.string("refreshToken"),
      scopes: try fields.optStringList("scopes") ?? [],
      additionalParameters: try fields.optStringMap("additionalParameters") ?? [:],
      clientAuthMethod: try fields.optString("clientAuthMethod") ?? "basic")
  }

  static func parseRegister(_ request: [String: Any]) throws -> RegisterRequest {
    let fields = Fields(request)
    return RegisterRequest(
      issuer: try fields.optString("issuer"),
      serviceConfiguration: try fields.serviceConfiguration(),
      connection: try fields.connection(),
      redirectUrls: try fields.stringList("redirectUrls"),
      responseTypes: try fields.optStringList("responseTypes"),
      grantTypes: try fields.optStringList("grantTypes"),
      subjectType: try fields.optString("subjectType"),
      tokenEndpointAuthMethod: try fields.optString("tokenEndpointAuthMethod"),
      additionalParameters: try fields.optStringMap("additionalParameters"))
  }

  static func parseLogout(_ request: [String: Any]) throws -> LogoutRequest {
    let fields = Fields(request)
    return LogoutRequest(
      issuer: try fields.optString("issuer"),
      serviceConfiguration: try fields.serviceConfiguration(),
      idToken: try fields.string("idToken"),
      postLogoutRedirectUrl: try fields.string("postLogoutRedirectUrl"),
      additionalParameters: try fields.optStringMap("additionalParameters"),
      dangerouslyAllowInsecureHttpRequests: try fields.flag("dangerouslyAllowInsecureHttpRequests", false),
      iosCustomBrowser: try fields.optString("iosCustomBrowser"),
      iosPrefersEphemeralSession: try fields.flag("iosPrefersEphemeralSession", false))
  }

  static func parseRevoke(_ request: [String: Any]) throws -> RevokeRequest {
    let fields = Fields(request)
    return RevokeRequest(
      issuer: try fields.optString("issuer"),
      revocationEndpoint: try fields.optString("revocationEndpoint"),
      clientId: try fields.string("clientId"),
      clientSecret: try fields.optString("clientSecret"),
      tokenToRevoke: try fields.string("tokenToRevoke"),
      sendClientId: try fields.flag("sendClientId", false),
      includeBasicAuth: try fields.flag("includeBasicAuth", false),
      timeout: try fields.optNumber("connectionTimeoutSeconds") ?? ConnectionOptions.defaultTimeout,
      dangerouslyAllowInsecureHttpRequests: try fields.flag("dangerouslyAllowInsecureHttpRequests", false))
  }

  /// The JS type name of a value, as the Android parser names React Native's readable types.
  static func typeName(_ value: Any) -> String {
    switch value {
    case is NSNull: return "Null"
    case let number as NSNumber: return CFGetTypeID(number) == CFBooleanGetTypeID() ? "Boolean" : "Number"
    case is String: return "String"
    case is [Any]: return "Array"
    case is [String: Any]: return "Map"
    default: return String(describing: type(of: value))
    }
  }

  /// One request map; `prefix` names a nested map in messages (`customHeaders.token`).
  private struct Fields {
    let map: [String: Any]
    let prefix: String

    init(_ map: [String: Any], prefix: String = "") {
      self.map = map
      self.prefix = prefix
    }

    private func field(_ key: String) -> String { prefix + key }

    /// The value of `key`, or nil when it is missing or null.
    private func value(_ key: String) -> Any? {
      guard let value = map[key], !(value is NSNull) else { return nil }
      return value
    }

    private func wrongType(_ field: String, _ expected: String, _ value: Any) -> RequestError {
      RequestError(message: "Request field \(field) must be a \(expected), not a \(RequestParser.typeName(value))")
    }

    func optString(_ key: String) throws -> String? {
      guard let value = value(key) else { return nil }
      guard let string = value as? String else { throw wrongType(field(key), "String", value) }
      return string
    }

    func string(_ key: String) throws -> String {
      guard let string = try optString(key) else { throw RequestError(message: "Request field \(field(key)) is missing") }
      return string
    }

    func flag(_ key: String, _ defaultValue: Bool) throws -> Bool {
      guard let value = value(key) else { return defaultValue }
      guard let number = value as? NSNumber, CFGetTypeID(number) == CFBooleanGetTypeID() else {
        throw wrongType(field(key), "Boolean", value)
      }
      return number.boolValue
    }

    func optNumber(_ key: String) throws -> Double? {
      guard let value = value(key) else { return nil }
      guard let number = value as? NSNumber, CFGetTypeID(number) != CFBooleanGetTypeID() else {
        throw wrongType(field(key), "Number", value)
      }
      return number.doubleValue
    }

    func optMap(_ key: String) throws -> Fields? {
      guard let value = value(key) else { return nil }
      guard let map = value as? [String: Any] else { throw wrongType(field(key), "Map", value) }
      return Fields(map, prefix: field(key) + ".")
    }

    /// A map of strings. A null entry is dropped; any other non-string entry is rejected.
    func optStringMap(_ key: String) throws -> [String: String]? {
      guard let nested = try optMap(key) else { return nil }
      var result: [String: String] = [:]
      for entry in nested.map.keys {
        if let string = try nested.optString(entry) { result[entry] = string }
      }
      return result
    }

    func optStringList(_ key: String) throws -> [String]? {
      guard let value = value(key) else { return nil }
      guard let array = value as? [Any] else { throw wrongType(field(key), "Array", value) }
      return try array.enumerated().map { index, element in
        guard let string = element as? String else { throw wrongType("\(field(key))[\(index)]", "String", element) }
        return string
      }
    }

    func stringList(_ key: String) throws -> [String] {
      guard let list = try optStringList(key) else { throw RequestError(message: "Request field \(field(key)) is missing") }
      return list
    }

    func serviceConfiguration() throws -> ServiceConfigurationRequest? {
      guard let configuration = try optMap("serviceConfiguration") else { return nil }
      return ServiceConfigurationRequest(
        authorizationEndpoint: try configuration.optString("authorizationEndpoint"),
        tokenEndpoint: try configuration.optString("tokenEndpoint"),
        registrationEndpoint: try configuration.optString("registrationEndpoint"),
        endSessionEndpoint: try configuration.optString("endSessionEndpoint"))
    }

    func connection() throws -> Connection {
      var customHeaders: CustomHeaders?
      if let headers = try optMap("customHeaders") {
        customHeaders = CustomHeaders(
          authorize: try headers.optStringMap("authorize"),
          token: try headers.optStringMap("token"),
          register: try headers.optStringMap("register"))
      }
      return Connection(
        customHeaders: customHeaders,
        additionalHeaders: try optStringMap("additionalHeaders"),
        timeout: try optNumber("connectionTimeoutSeconds") ?? ConnectionOptions.defaultTimeout,
        dangerouslyAllowInsecureHttpRequests: try flag("dangerouslyAllowInsecureHttpRequests", false))
    }
  }
}
