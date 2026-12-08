import XCTest
@testable import RNAppAuthCore

/// Parses every request of test-fixtures/request-matrix.json that reaches native code on iOS and
/// checks it against the fixture: sent values arrive unchanged, absent or null values take the
/// contract default, and every key sent is read unless only Android uses it. Then one
/// wrong-typed value per kind of key, which must reject naming the key, never be coerced to absent.
final class RequestParserTests: XCTestCase {
  /// The iOS column of test-fixtures/request-defaults.json.
  static let defaultTimeout: Double = {
    let defaults = try! loadFixtureJSON("request-defaults.json") as! [String: Any]
    return ((defaults["connectionTimeoutSeconds"] as! [String: Any])["ios"] as! NSNumber).doubleValue
  }()

  /// Keys only Android reads; JS sends them on both platforms.
  static let androidOnly: Set<String> = [
    "androidAllowCustomBrowsers", "androidTrustedWebActivity", "androidPrefersEphemeralSession", "androidUseAuthTab",
  ]

  func testParsesEveryIOSRequestOfTheMatrix() throws {
    let matrix = try XCTUnwrap(loadFixtureJSON("request-matrix.json") as? [String: Any])
    let cases = try XCTUnwrap(matrix["cases"] as? [[String: Any]])
    var parsed = 0
    for testCase in cases where (testCase["platforms"] as? [String])?.contains("ios") == true {
      // A spec method without a request (cancel) has nothing to parse.
      if testCase["request"] is NSNull { continue }
      let id = try XCTUnwrap(testCase["id"] as? String)
      let request = try XCTUnwrap(testCase["request"] as? [String: Any])
      let method = try XCTUnwrap(testCase["nativeMethod"] as? String)
      let read: [String: Any]
      switch method {
      case "authorize": read = Self.fields(try RequestParser.parseAuthorize(request))
      case "refresh": read = Self.fields(try RequestParser.parseRefresh(request))
      case "registerClient": read = Self.fields(try RequestParser.parseRegister(request))
      case "logout": read = Self.fields(try RequestParser.parseLogout(request))
      case "revoke": read = Self.fields(try RequestParser.parseRevoke(request))
      default: XCTFail("\(id): \(method) has no iOS parser"); continue
      }
      XCTAssertEqual(read as NSDictionary, Self.expected(request, method) as NSDictionary, id)
      parsed += 1
    }
    XCTAssertEqual(parsed, 15)
  }

  func testRejectsAWrongTypedValueNamingTheKey() {
    let cases: [(String, Any, String)] = [
      ("clientId", 1, "Request field clientId must be a String, not a Number"),
      ("issuer", true, "Request field issuer must be a String, not a Boolean"),
      ("useNonce", "yes", "Request field useNonce must be a Boolean, not a String"),
      ("usePKCE", 1, "Request field usePKCE must be a Boolean, not a Number"),
      ("connectionTimeoutSeconds", "7", "Request field connectionTimeoutSeconds must be a Number, not a String"),
      ("connectionTimeoutSeconds", true, "Request field connectionTimeoutSeconds must be a Number, not a Boolean"),
      ("scopes", "openid", "Request field scopes must be a Array, not a String"),
      ("scopes", ["openid", 2], "Request field scopes[1] must be a String, not a Number"),
      ("additionalParameters", ["a", "b"], "Request field additionalParameters must be a Map, not a Array"),
      ("additionalParameters", ["prompt": 1], "Request field additionalParameters.prompt must be a String, not a Number"),
      ("additionalHeaders", ["X": ["nested": "map"]], "Request field additionalHeaders.X must be a String, not a Map"),
      ("customHeaders", "x", "Request field customHeaders must be a Map, not a String"),
      ("customHeaders", ["token": ["X-Token": 5]], "Request field customHeaders.token.X-Token must be a String, not a Number"),
      ("serviceConfiguration", "x", "Request field serviceConfiguration must be a Map, not a String"),
      ("serviceConfiguration", ["tokenEndpoint": 5], "Request field serviceConfiguration.tokenEndpoint must be a String, not a Number"),
      ("iosCustomBrowser", 3, "Request field iosCustomBrowser must be a String, not a Number"),
      ("iosPrefersEphemeralSession", "true", "Request field iosPrefersEphemeralSession must be a Boolean, not a String"),
      ("dangerouslyAllowInsecureHttpRequests", 0, "Request field dangerouslyAllowInsecureHttpRequests must be a Boolean, not a Number"),
    ]
    for (key, value, message) in cases {
      var request = Self.authorize
      request[key] = value
      XCTAssertThrowsError(try RequestParser.parseAuthorize(request), key) { error in
        XCTAssertEqual((error as? RequestError)?.message, message)
        XCTAssertEqual((error as? RequestError)?.failure.code, ErrorCode.configurationError)
      }
    }
  }

  func testRejectsWrongTypedKeysOfTheOtherRequests() {
    var refresh = Self.refresh
    refresh["refreshToken"] = 1
    XCTAssertThrowsError(try RequestParser.parseRefresh(refresh))
    refresh = Self.refresh
    // iOS does not use it on refresh, but a wrong type is still rejected, as Android does.
    refresh["iosCustomBrowser"] = 1
    XCTAssertThrowsError(try RequestParser.parseRefresh(refresh))
    var register = Self.register
    register["grantTypes"] = [1]
    XCTAssertThrowsError(try RequestParser.parseRegister(register)) { error in
      XCTAssertEqual((error as? RequestError)?.message, "Request field grantTypes[0] must be a String, not a Number")
    }
    var logout = Self.logout
    logout["postLogoutRedirectUrl"] = ["x"]
    XCTAssertThrowsError(try RequestParser.parseLogout(logout))
  }

  func testRejectsAMissingRequiredKey() {
    for (key, parse) in [
      ("clientId", { try RequestParser.parseAuthorize(Self.without("clientId", Self.authorize)) as Any }),
      ("redirectUrl", { try RequestParser.parseAuthorize(Self.without("redirectUrl", Self.authorize)) as Any }),
      ("refreshToken", { try RequestParser.parseRefresh(Self.without("refreshToken", Self.refresh)) as Any }),
      ("redirectUrls", { try RequestParser.parseRegister(Self.without("redirectUrls", Self.register)) as Any }),
      ("idToken", { try RequestParser.parseLogout(Self.without("idToken", Self.logout)) as Any }),
      ("postLogoutRedirectUrl", { try RequestParser.parseLogout(Self.without("postLogoutRedirectUrl", Self.logout)) as Any }),
    ] as [(String, () throws -> Any)] {
      XCTAssertThrowsError(try parse(), key) { error in
        XCTAssertEqual((error as? RequestError)?.message, "Request field \(key) is missing")
      }
    }
  }

  func testParsesARevokeRequest() throws {
    let parsed = try RequestParser.parseRevoke([
      "issuer": "https://issuer.example", "revocationEndpoint": "https://issuer.example/revoke", "clientId": "client-id",
      "clientSecret": "client-secret", "tokenToRevoke": "token", "sendClientId": true, "includeBasicAuth": true,
      "dangerouslyAllowInsecureHttpRequests": true, "connectionTimeoutSeconds": 7,
    ])
    XCTAssertEqual(parsed.issuer, "https://issuer.example")
    XCTAssertEqual(parsed.revocationEndpoint, "https://issuer.example/revoke")
    XCTAssertEqual(parsed.clientId, "client-id")
    XCTAssertEqual(parsed.clientSecret, "client-secret")
    XCTAssertEqual(parsed.tokenToRevoke, "token")
    XCTAssertEqual([parsed.sendClientId, parsed.includeBasicAuth, parsed.dangerouslyAllowInsecureHttpRequests], [true, true, true])
    XCTAssertEqual(parsed.timeout, 7)

    let minimal = try RequestParser.parseRevoke(["clientId": "client-id", "tokenToRevoke": "token", "issuer": NSNull()])
    XCTAssertNil(minimal.issuer)
    XCTAssertNil(minimal.revocationEndpoint)
    XCTAssertNil(minimal.clientSecret)
    XCTAssertEqual([minimal.sendClientId, minimal.includeBasicAuth, minimal.dangerouslyAllowInsecureHttpRequests], [false, false, false])
    XCTAssertEqual(minimal.timeout, Self.defaultTimeout)
  }

  func testRejectsABadRevokeRequest() {
    let valid: [String: Any] = ["clientId": "client-id", "tokenToRevoke": "token"]
    for key in ["clientId", "tokenToRevoke"] {
      XCTAssertThrowsError(try RequestParser.parseRevoke(Self.without(key, valid)), key) { error in
        XCTAssertEqual((error as? RequestError)?.message, "Request field \(key) is missing")
      }
    }
    let wrongTypes: [(String, Any, String)] = [
      ("tokenToRevoke", 1, "Request field tokenToRevoke must be a String, not a Number"),
      ("revocationEndpoint", true, "Request field revocationEndpoint must be a String, not a Boolean"),
      ("sendClientId", "yes", "Request field sendClientId must be a Boolean, not a String"),
      ("includeBasicAuth", 1, "Request field includeBasicAuth must be a Boolean, not a Number"),
      ("connectionTimeoutSeconds", "15", "Request field connectionTimeoutSeconds must be a Number, not a String"),
    ]
    for (key, value, message) in wrongTypes {
      var request = valid
      request[key] = value
      XCTAssertThrowsError(try RequestParser.parseRevoke(request), key) { error in
        XCTAssertEqual((error as? RequestError)?.message, message)
      }
    }
  }

  func testNullMeansAbsent() throws {
    var request = Self.authorize
    request["connectionTimeoutSeconds"] = NSNull()
    request["clientSecret"] = NSNull()
    request["useNonce"] = NSNull()
    request["clientAuthMethod"] = NSNull()
    let parsed = try RequestParser.parseAuthorize(request)
    XCTAssertEqual(parsed.connection.timeout, Self.defaultTimeout)
    XCTAssertNil(parsed.clientSecret)
    XCTAssertTrue(parsed.useNonce)
    XCTAssertEqual(parsed.clientAuthMethod, "basic")
  }

  func testDropsANullMapEntry() throws {
    var request = Self.authorize
    request["additionalParameters"] = ["prompt": "login", "audience": NSNull()]
    XCTAssertEqual(try RequestParser.parseAuthorize(request).additionalParameters, ["prompt": "login"])
  }

  func testIgnoresUnknownKeys() throws {
    var request = Self.authorize
    request["somethingNew"] = 42
    XCTAssertEqual(try RequestParser.parseAuthorize(request).clientId, "client-id")
  }

  /// Each row of test-fixtures/request-rejections.json patches a matrix request; iOS must take or refuse it as the row says.
  func testTakesOrRefusesEachRejectionRowAsTheFixtureSays() throws {
    let matrix = try XCTUnwrap(loadFixtureJSON("request-matrix.json") as? [String: Any])
    let cases = try XCTUnwrap(matrix["cases"] as? [[String: Any]])
    let fixture = try XCTUnwrap(loadFixtureJSON("request-rejections.json") as? [String: Any])
    let rows = try XCTUnwrap(fixture["rows"] as? [[String: Any]])
    XCTAssertFalse(rows.isEmpty)
    for row in rows {
      let id = try XCTUnwrap(row["id"] as? String)
      let testCase = try XCTUnwrap(cases.first { $0["id"] as? String == row["case"] as? String }, id)
      var request = try XCTUnwrap(testCase["request"] as? [String: Any], id)
      for (key, value) in row["request"] as? [String: Any] ?? [:] { request[key] = value }
      for key in row["remove"] as? [String] ?? [] { request.removeValue(forKey: key) }
      let outcome: String
      do {
        switch testCase["nativeMethod"] as? String {
        case "authorize": _ = try RequestParser.parseAuthorize(request)
        case "refresh": _ = try RequestParser.parseRefresh(request)
        case "registerClient": _ = try RequestParser.parseRegister(request)
        case "logout": _ = try RequestParser.parseLogout(request)
        case "revoke": _ = try RequestParser.parseRevoke(request)
        default: XCTFail("\(id): no iOS parser"); continue
        }
        outcome = "accepts"
      } catch is RequestError {
        outcome = "rejects"
      }
      XCTAssertEqual(outcome, row["ios"] as? String, id)
    }
  }

  // MARK: - Helpers

  static let authorize: [String: Any] = [
    "issuer": "https://issuer.example", "clientId": "client-id", "redirectUrl": "com.example:/cb", "scopes": ["openid"],
  ]
  static let refresh: [String: Any] = [
    "issuer": "https://issuer.example", "clientId": "client-id", "redirectUrl": "com.example:/cb", "refreshToken": "r",
  ]
  static let register: [String: Any] = ["issuer": "https://issuer.example", "redirectUrls": ["com.example:/cb"]]
  static let logout: [String: Any] = [
    "issuer": "https://issuer.example", "idToken": "id", "postLogoutRedirectUrl": "com.example:/out",
  ]

  static func without(_ key: String, _ request: [String: Any]) -> [String: Any] {
    var copy = request
    copy[key] = nil
    return copy
  }

  /// What the parser should read from a fixture request: no nulls, no Android-only keys, no
  /// endpoint configuration's revocation endpoint (revoke sends its own key), and the contract
  /// defaults filled in.
  static func expected(_ request: [String: Any], _ method: String) -> [String: Any] {
    var expected = request.filter { !($0.value is NSNull) && !androidOnly.contains($0.key) }
    if var configuration = expected["serviceConfiguration"] as? [String: Any] {
      configuration["revocationEndpoint"] = nil
      expected["serviceConfiguration"] = configuration
    }
    var defaults: [String: Any] = ["dangerouslyAllowInsecureHttpRequests": false]
    switch method {
    case "authorize":
      defaults.merge(
        [
          "connectionTimeoutSeconds": defaultTimeout, "useNonce": true, "usePKCE": true, "clientAuthMethod": "basic",
          "skipCodeExchange": false, "iosPrefersEphemeralSession": false,
        ]) { a, _ in a }
    case "refresh":
      defaults.merge(["connectionTimeoutSeconds": defaultTimeout, "scopes": [String](), "additionalParameters": [String: String](), "clientAuthMethod": "basic"]) { a, _ in a }
      // Read for its type only; refresh opens no browser.
      expected["iosCustomBrowser"] = nil
    case "registerClient":
      defaults["connectionTimeoutSeconds"] = defaultTimeout
    case "revoke":
      break
    default:
      defaults["iosPrefersEphemeralSession"] = false
    }
    return expected.merging(defaults) { sent, _ in sent }
  }

  static func fields(_ request: AuthorizeRequest) -> [String: Any] {
    var fields = common(request.issuer, request.serviceConfiguration, request.connection)
    fields["clientId"] = request.clientId
    fields["clientSecret"] = request.clientSecret
    fields["redirectUrl"] = request.redirectUrl
    fields["scopes"] = request.scopes
    fields["additionalParameters"] = request.additionalParameters
    fields["useNonce"] = request.useNonce
    fields["usePKCE"] = request.usePKCE
    fields["clientAuthMethod"] = request.clientAuthMethod
    fields["skipCodeExchange"] = request.skipCodeExchange
    fields["iosCustomBrowser"] = request.iosCustomBrowser
    fields["iosPrefersEphemeralSession"] = request.iosPrefersEphemeralSession
    return fields
  }

  static func fields(_ request: RefreshRequest) -> [String: Any] {
    var fields = common(request.issuer, request.serviceConfiguration, request.connection)
    fields["clientId"] = request.clientId
    fields["clientSecret"] = request.clientSecret
    fields["redirectUrl"] = request.redirectUrl
    fields["refreshToken"] = request.refreshToken
    fields["scopes"] = request.scopes
    fields["additionalParameters"] = request.additionalParameters
    fields["clientAuthMethod"] = request.clientAuthMethod
    return fields
  }

  static func fields(_ request: RegisterRequest) -> [String: Any] {
    var fields = common(request.issuer, request.serviceConfiguration, request.connection)
    fields["redirectUrls"] = request.redirectUrls
    fields["responseTypes"] = request.responseTypes
    fields["grantTypes"] = request.grantTypes
    fields["subjectType"] = request.subjectType
    fields["tokenEndpointAuthMethod"] = request.tokenEndpointAuthMethod
    fields["additionalParameters"] = request.additionalParameters
    return fields
  }

  static func fields(_ request: LogoutRequest) -> [String: Any] {
    var fields: [String: Any] = [:]
    fields["issuer"] = request.issuer
    fields["serviceConfiguration"] = request.serviceConfiguration.map(endpoints)
    fields["idToken"] = request.idToken
    fields["postLogoutRedirectUrl"] = request.postLogoutRedirectUrl
    fields["additionalParameters"] = request.additionalParameters
    fields["dangerouslyAllowInsecureHttpRequests"] = request.dangerouslyAllowInsecureHttpRequests
    fields["iosCustomBrowser"] = request.iosCustomBrowser
    fields["iosPrefersEphemeralSession"] = request.iosPrefersEphemeralSession
    return fields
  }

  static func fields(_ request: RevokeRequest) -> [String: Any] {
    var fields: [String: Any] = [:]
    fields["issuer"] = request.issuer
    fields["revocationEndpoint"] = request.revocationEndpoint
    fields["clientId"] = request.clientId
    fields["clientSecret"] = request.clientSecret
    fields["tokenToRevoke"] = request.tokenToRevoke
    fields["sendClientId"] = request.sendClientId
    fields["includeBasicAuth"] = request.includeBasicAuth
    fields["dangerouslyAllowInsecureHttpRequests"] = request.dangerouslyAllowInsecureHttpRequests
    fields["connectionTimeoutSeconds"] = request.timeout
    return fields
  }

  private static func common(_ issuer: String?, _ configuration: ServiceConfigurationRequest?, _ connection: Connection) -> [String: Any] {
    var fields: [String: Any] = [:]
    fields["issuer"] = issuer
    fields["serviceConfiguration"] = configuration.map(endpoints)
    if let headers = connection.customHeaders {
      var custom: [String: Any] = [:]
      custom["authorize"] = headers.authorize
      custom["token"] = headers.token
      custom["register"] = headers.register
      fields["customHeaders"] = custom
    }
    fields["additionalHeaders"] = connection.additionalHeaders
    fields["connectionTimeoutSeconds"] = connection.timeout
    fields["dangerouslyAllowInsecureHttpRequests"] = connection.dangerouslyAllowInsecureHttpRequests
    return fields
  }

  private static func endpoints(_ configuration: ServiceConfigurationRequest) -> [String: Any] {
    var fields: [String: Any] = [:]
    fields["authorizationEndpoint"] = configuration.authorizationEndpoint
    fields["tokenEndpoint"] = configuration.tokenEndpoint
    fields["registrationEndpoint"] = configuration.registrationEndpoint
    fields["endSessionEndpoint"] = configuration.endSessionEndpoint
    return fields
  }
}

/// `ConnectionOptions.of`, the merge Android does in protocol/Connections.kt.
final class ConnectionOptionsTests: XCTestCase {
  func testTheEndpointsHeadersWinOverAdditionalHeaders() {
    let connection = Connection(
      customHeaders: CustomHeaders(authorize: ["X": "authorize"], token: ["X": "token", "T": "t"], register: ["R": "r"]),
      additionalHeaders: ["X": "every", "E": "e"], timeout: 9)
    XCTAssertEqual(ConnectionOptions.of(.token, connection), ConnectionOptions(headers: ["X": "token", "T": "t", "E": "e"], timeout: 9))
    XCTAssertEqual(ConnectionOptions.of(.authorize, connection).headers, ["X": "authorize", "E": "e"])
    XCTAssertEqual(ConnectionOptions.of(.register, connection).headers, ["X": "every", "E": "e", "R": "r"])
    XCTAssertEqual(ConnectionOptions.of(nil, connection).headers, ["X": "every", "E": "e"])
  }

  func testNoHeadersAndTheDefaultTimeout() {
    XCTAssertEqual(ConnectionOptions.of(.token, Connection()), ConnectionOptions(headers: [:], timeout: RequestParserTests.defaultTimeout))
    XCTAssertEqual(ConnectionOptions.logout(allowInsecureHttp: false), ConnectionOptions(headers: [:], timeout: RequestParserTests.defaultTimeout))
  }

  func testOnlyTheEndpointsEntry() {
    let connection = Connection(customHeaders: CustomHeaders(token: ["T": "t"]))
    XCTAssertEqual(ConnectionOptions.of(.token, connection).headers, ["T": "t"])
    XCTAssertEqual(ConnectionOptions.of(.register, connection).headers, [:])
  }

  func testAZeroTimeoutIsKept() throws {
    let parsed = try RequestParser.parseAuthorize(RequestParserTests.authorize.merging(["connectionTimeoutSeconds": 0]) { _, b in b })
    XCTAssertEqual(ConnectionOptions.of(.token, parsed.connection).timeout, 0)
  }
}
