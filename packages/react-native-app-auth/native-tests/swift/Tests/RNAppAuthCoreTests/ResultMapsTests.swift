import XCTest
@testable import RNAppAuthCore

/// Every result map against the 10.0 column of test-fixtures/result-shapes.json: with every field
/// set it has exactly the keys 10.0 lists for its method, each of the listed type; with every field
/// absent only the lists and maps remain.
final class ResultMapsTests: XCTestCase {
  static let date = Date(timeIntervalSince1970: 1_767_225_600)  // 2026-01-01T00:00:00Z
  static let dateString = "2026-01-01T00:00:00Z"

  static let token = TokenFields(
    accessToken: "access", accessTokenExpirationDate: date, idToken: "id", refreshToken: "refresh", tokenType: "Bearer",
    additionalParameters: ["token_extra": "t"])
  static let authorization = AuthorizationFields(
    authorizationCode: "code", state: "state", scope: "openid profile", accessToken: "front", accessTokenExpirationDate: date,
    idToken: "front-id", tokenType: "Bearer", additionalParameters: ["session_state": "s"], codeVerifier: "verifier",
    nonce: "nonce")
  static let registration = RegistrationFields(
    clientId: "client", clientIdIssuedAt: date, clientSecret: "secret", clientSecretExpiresAt: date,
    registrationAccessToken: "rat", registrationClientUri: "https://issuer.example/register/client",
    tokenEndpointAuthMethod: "client_secret_basic", additionalParameters: ["client_name": "Example"])
  static let endSession = EndSessionFields(state: "state", idTokenHint: "id", postLogoutRedirectUri: "com.example:/logout")

  /// The maps by the fixture's method names, with every field set and with none.
  static let maps: [String: (full: [String: Any], empty: [String: Any])] = [
    "authorize(full exchange)": (
      ResultMaps.authorizeTokens(token, authorization), ResultMaps.authorizeTokens(TokenFields(), AuthorizationFields())
    ),
    "authorize(skipCodeExchange)": (ResultMaps.authorizeCode(authorization), ResultMaps.authorizeCode(AuthorizationFields())),
    "refresh": (ResultMaps.refresh(token), ResultMaps.refresh(TokenFields())),
    "registerClient": (ResultMaps.register(registration), ResultMaps.register(RegistrationFields())),
    "logout": (ResultMaps.endSession(endSession), ResultMaps.endSession(EndSessionFields())),
  ]

  func testEveryResultHasThe10KeysAndTypes() throws {
    let shapes = try XCTUnwrap(loadFixtureJSON("result-shapes.json") as? [String: Any])
    let results = try XCTUnwrap(shapes["results"] as? [String: Any])
    var checked = 0
    for (method, entry) in results {
      guard let keys = (entry as? [String: Any])?["keys"] as? [String: [String: String]] else { continue }
      let (full, empty) = try XCTUnwrap(Self.maps[method], "no map for \(method)")
      // A key is in the 10.0 shape unless 10.0 (or, without a 10.0 note, iOS today) says absent.
      let present = keys.filter { !(($0.value["10.0"] ?? $0.value["ios"] ?? "").hasPrefix("absent")) }
      XCTAssertEqual(Set(full.keys), Set(present.keys), method)
      let always = present.filter { $0.value["type"] == "map" || $0.value["type"] == "string[]" }
      XCTAssertEqual(Set(empty.keys), Set(always.keys), method)
      for (key, spec) in present {
        try Self.checkType(full[key] as Any, spec["type"]!, "\(method).\(key)")
      }
      checked += 1
    }
    XCTAssertEqual(checked, 5)
  }

  /// The `shape` of the resumePendingAuthorize row: iOS keeps nothing to claim, so the core resolves
  /// the fixture's iOS value.
  @MainActor
  func testResumeResolvesTheFixtureValue() throws {
    let shapes = try XCTUnwrap(loadFixtureJSON("result-shapes.json") as? [String: Any])
    let row = try XCTUnwrap((shapes["results"] as? [String: Any])?["resumePendingAuthorize"] as? [String: Any])
    let shape = try XCTUnwrap(row["shape"] as? [String: Any])
    XCTAssert(shape["ios"] is NSNull, "the fixture's iOS resume value is \(String(describing: shape["ios"]))")
    var reply: Settlement?
    AppAuthCore(platform: FakePlatform()).resumePendingAuthorize { reply = $0 }
    guard case .success(let value) = reply else { return XCTFail("resume gave \(String(describing: reply))") }
    XCTAssertNil(value)
  }

  /// The `shape` of the revoke row: the core resolves the fixture's iOS value.
  @MainActor
  func testRevokeResolvesTheFixtureValue() throws {
    let shapes = try XCTUnwrap(loadFixtureJSON("result-shapes.json") as? [String: Any])
    let row = try XCTUnwrap((shapes["results"] as? [String: Any])?["revoke"] as? [String: Any])
    let native = try XCTUnwrap((row["shape"] as? [String: Any])?["native"] as? [String: Any])
    XCTAssert(native["ios"] is NSNull, "the fixture's iOS revoke value is \(String(describing: native["ios"]))")
    let platform = FakePlatform()
    let core = AppAuthCore(platform: platform)
    var reply: Settlement?
    core.revoke(
      RevokeRequest(issuer: nil, revocationEndpoint: "https://issuer.example/revoke", clientId: "client", tokenToRevoke: "token")
    ) { reply = $0 }
    platform.revocations.first?.done(.success(nil))
    guard case .success(let value) = reply else { return XCTFail("revoke gave \(String(describing: reply))") }
    XCTAssertNil(value)
  }

  func testValues() {
    let tokens = ResultMaps.authorizeTokens(Self.token, Self.authorization)
    XCTAssertEqual(tokens["accessTokenExpirationDate"] as? String, Self.dateString)
    XCTAssertEqual(tokens["scopes"] as? [String], ["openid", "profile"])
    XCTAssertEqual(tokens["authorizeAdditionalParameters"] as? [String: String], ["session_state": "s"])
    XCTAssertEqual(tokens["tokenAdditionalParameters"] as? [String: String], ["token_extra": "t"])
    let code = ResultMaps.authorizeCode(Self.authorization)
    XCTAssertEqual(code["state"] as? String, "state")
    XCTAssertEqual(code["codeVerifier"] as? String, "verifier")
    XCTAssertNil(ResultMaps.authorizeCode(AuthorizationFields(codeVerifier: ""))["codeVerifier"])
    // The nonce follows the verifier's rule: only when one was sent, so a backend that exchanges the
    // code can check the ID token's nonce (OIDC Core 3.1.3.7).
    XCTAssertEqual(code["nonce"] as? String, "nonce")
    XCTAssertNil(ResultMaps.authorizeCode(AuthorizationFields(nonce: ""))["nonce"])
    XCTAssertNil(ResultMaps.authorizeCode(AuthorizationFields(nonce: nil))["nonce"])
    XCTAssertNil(ResultMaps.authorizeTokens(Self.token, Self.authorization)["nonce"])
    XCTAssertNil(code["accessTokenExpirationTime"])
  }

  func testRegistrationDates() {
    // #1131 and V5: the seconds are read as seconds, and a secret that never expires has no date.
    let map = ResultMaps.register(
      RegistrationFields(clientId: "c", clientIdIssuedAt: Self.date, clientSecretExpiresAt: Date(timeIntervalSince1970: 0)))
    XCTAssertEqual(map["clientIdIssuedAt"] as? String, Self.dateString)
    XCTAssertNil(map["clientSecretExpiresAt"])
    XCTAssertEqual(ResultMaps.register(Self.registration)["registrationClientUri"] as? String, "https://issuer.example/register/client")
  }

  func testScopes() {
    XCTAssertEqual(ResultMaps.scopes(nil), [])
    XCTAssertEqual(ResultMaps.scopes(""), [])
    XCTAssertEqual(ResultMaps.scopes("openid"), ["openid"])
    XCTAssertEqual(ResultMaps.scopes("openid  email "), ["openid", "", "email"])
  }

  func testParametersAreFlatStrings() {
    let flat = ResultMaps.flat([
      "s": "text", "n": NSNumber(value: 3600), "b": NSNumber(value: true), "o": ["a": 1, "b": "x/y"], "l": ["x", 2],
      "null": NSNull(), "u": URL(string: "https://example.com/x")!,
    ])
    XCTAssertEqual(
      flat, ["s": "text", "n": "3600", "b": "true", "o": #"{"a":1,"b":"x/y"}"#, "l": #"["x",2]"#, "u": "https://example.com/x"])
    XCTAssertEqual(ResultMaps.flat(nil), [:])
  }

  func testDateFormat() {
    XCTAssertEqual(ResultMaps.format(Date(timeIntervalSince1970: 0.999)), "1970-01-01T00:00:00Z")
  }

  static func checkType(_ value: Any, _ type: String, _ name: String) throws {
    switch type {
    case "string", "string|null":
      XCTAssert(value is String, "\(name) is \(value)")
    case "string(date)":
      let text = try XCTUnwrap(value as? String, name)
      XCTAssertNotNil(text.range(of: #"^\d{4}-\d\d-\d\dT\d\d:\d\d:\d\dZ$"#, options: .regularExpression), "\(name) is \(text)")
    case "string[]":
      XCTAssert(value is [String], "\(name) is \(value)")
    case "map":
      XCTAssert(value is [String: String], "\(name) is \(value)")
    default:
      XCTFail("\(name) has the unknown type \(type)")
    }
  }
}

/// AppAuth errors to codes, messages and session outcomes.
final class ErrorMappingTests: XCTestCase {
  func testAProviderErrorIsTheCode() {
    for (domain, fallback) in [
      (ErrorMapping.tokenDomain, ErrorMapping.tokenExchangeFailed), (ErrorMapping.tokenDomain, ErrorMapping.tokenRefreshFailed),
      (ErrorMapping.registrationDomain, ErrorMapping.registrationFailed),
    ] {
      let failure = ErrorMapping.failure(
        ErrorFields(domain: domain, code: -10, description: "AppAuth text", oauthError: "invalid_grant", oauthErrorDescription: "expired"),
        fallback: fallback)
      XCTAssertEqual(failure, Failure(code: "invalid_grant", message: "expired"))
    }
    // Any value, not only the RFC 6749 ones, as on Android.
    XCTAssertEqual(
      ErrorMapping.failure(ErrorFields(domain: ErrorMapping.tokenDomain, code: -0xF000, oauthError: "login_required"), fallback: "x").code,
      "login_required")
  }

  func testANonOAuthErrorTakesTheFallback() {
    let network = ErrorFields(domain: ErrorMapping.generalDomain, code: -5, description: "Network error", underlying: "The request timed out.")
    XCTAssertEqual(
      ErrorMapping.failure(network, fallback: ErrorMapping.tokenRefreshFailed),
      Failure(code: "token_refresh_failed", message: "Network error", nativeError: "The request timed out."))
    // A nonce mismatch fails AppAuth's ID token checks.
    let idToken = ErrorFields(domain: ErrorMapping.generalDomain, code: ErrorMapping.idTokenFailedValidation, description: "Nonce mismatch")
    XCTAssertEqual(ErrorMapping.failure(idToken, fallback: ErrorMapping.tokenExchangeFailed).code, "token_exchange_failed")
    // An HTTP error without an OAuth body.
    let http = ErrorFields(domain: ErrorMapping.httpDomain, code: 500, description: "Internal Server Error")
    XCTAssertEqual(ErrorMapping.failure(http, fallback: ErrorMapping.registrationFailed).code, "registration_failed")
    // An OAuth domain with no error value.
    let bare = ErrorFields(domain: ErrorMapping.tokenDomain, code: -0xF000, description: "odd", oauthError: "")
    XCTAssertEqual(ErrorMapping.failure(bare, fallback: ErrorMapping.tokenExchangeFailed).code, "token_exchange_failed")
  }

  /// AppAuth-iOS puts the whole HTTP response body in the underlying error of the remote-http
  /// domain (`OIDErrorUtilities HTTPErrorWithHTTPResponse:data:`), for discovery, the token
  /// request and registration, with or without an OAuth error. For a 4xx reply whose `error` is
  /// not a string, AppAuth also copies that body into the outer description
  /// (`OIDErrorUtilities OAuthErrorWithDomain:OAuthResponse:underlyingError:`).
  func testAnHttpErrorBodyNeverReachesTheRejection() {
    let marker = "BODY-ONLY-MARKER"
    let body = "<html>\(marker) session=abc</html>"
    let server = ErrorFields(
      domain: ErrorMapping.generalDomain, code: -6, description: "Non-200 HTTP response (502) making token request to 'https://issuer.example/token'.",
      underlying: body, underlyingDomain: ErrorMapping.httpDomain, underlyingCode: 502)
    let oauth = ErrorFields(
      domain: ErrorMapping.tokenDomain, code: -10, description: "bad grant", oauthError: "invalid_grant",
      oauthErrorDescription: "The code expired", underlying: "{\"error\":\"invalid_grant\",\"hint\":\"\(marker)\"}",
      underlyingDomain: ErrorMapping.httpDomain, underlyingCode: 400)
    // The HTTP error itself, with the body as its description.
    let bare = ErrorFields(domain: ErrorMapping.httpDomain, code: 500, description: body)
    let nonStringError = "{\"error\":42,\"detail\":\"\(marker)\"}"
    let notOAuth = ErrorFields(
      domain: ErrorMapping.generalDomain, code: -5, description: nonStringError,
      underlying: nonStringError, underlyingDomain: ErrorMapping.httpDomain, underlyingCode: 400)
    let failures = [
      ErrorMapping.failure(server, fallback: ErrorMapping.tokenExchangeFailed),
      ErrorMapping.failure(oauth, fallback: ErrorMapping.tokenRefreshFailed),
      ErrorMapping.discovery(server),
      ErrorMapping.failure(bare, fallback: ErrorMapping.registrationFailed),
      ErrorMapping.failure(notOAuth, fallback: ErrorMapping.tokenRefreshFailed),
      ErrorMapping.failure(notOAuth, fallback: ErrorMapping.registrationFailed),
    ]
    for failure in failures {
      XCTAssertFalse("\(failure)".contains(marker), "\(failure)")
    }
    XCTAssertEqual(failures[0], Failure(code: "token_exchange_failed", message: server.description, nativeError: "HTTP status 502"))
    XCTAssertEqual(failures[1], Failure(code: "invalid_grant", message: "The code expired", nativeError: "HTTP status 400"))
    XCTAssertEqual(failures[2].nativeError, "HTTP status 502")
    XCTAssertEqual(failures[3], Failure(code: "registration_failed", message: "HTTP status 500"))
    XCTAssertEqual(failures[4], Failure(code: "token_refresh_failed", message: "HTTP status 400", nativeError: "HTTP status 400"))
    XCTAssertEqual(failures[5], Failure(code: "registration_failed", message: "HTTP status 400", nativeError: "HTTP status 400"))
  }

  func testDiscoveryIsAlwaysAFetchError() {
    let oauth = ErrorFields(domain: ErrorMapping.authorizationDomain, code: -2, description: "bad", oauthError: "invalid_request")
    XCTAssertEqual(ErrorMapping.discovery(oauth).code, "service_configuration_fetch_error")
    XCTAssertEqual(ErrorMapping.discovery(nil), Failure(code: "service_configuration_fetch_error", message: "Failed to fetch configuration"))
  }

  func testSessionOutcomes() {
    for kind in [FlowKind.authorize, .logout] {
      guard
        case .userCancelled = ErrorMapping.sessionOutcome(
          ErrorFields(domain: ErrorMapping.generalDomain, code: ErrorMapping.userCanceledAuthorizationFlow, description: "cancelled"),
          kind: kind)
      else { return XCTFail("−3 is a user cancel") }

      let denied = ErrorMapping.sessionOutcome(
        ErrorFields(
          domain: ErrorMapping.authorizationDomain, code: -4, description: "x", oauthError: "access_denied",
          oauthErrorDescription: "The user said no", redirectState: "other"), kind: kind)
      guard case .redirect(let redirect) = denied else { return XCTFail("an OAuth error is a redirect") }
      XCTAssertEqual(redirect.error?.code, "access_denied")
      XCTAssertEqual(redirect.error?.message, "The user said no")

      let mismatch = ErrorMapping.sessionOutcome(
        ErrorFields(domain: ErrorMapping.authorizationDomain, code: ErrorMapping.oauthClientError, description: "State mismatch", redirectState: "forged", redirectIss: "https://issuer.example"),
        kind: kind)
      guard case .redirect(let forged) = mismatch else { return XCTFail("a state mismatch is a redirect") }
      XCTAssertNil(forged.error)
      XCTAssertEqual(forged.state, "forged")
      XCTAssertEqual(forged.iss, "https://issuer.example")

      let deniedElsewhere = ErrorMapping.sessionOutcome(
        ErrorFields(
          domain: ErrorMapping.authorizationDomain, code: ErrorMapping.oauthClientError, description: "State mismatch",
          redirectState: "forged", redirectError: "access_denied", redirectErrorDescription: "The user said no"),
        kind: kind)
      guard case .redirect(let deniedRedirect) = deniedElsewhere else { return XCTFail("a state mismatch is a redirect") }
      XCTAssertEqual(deniedRedirect.error?.code, "access_denied", "the error wins over the state check, as on Android")
      XCTAssertEqual(deniedRedirect.error?.message, "The user said no")
      XCTAssertEqual(deniedRedirect.state, "forged")

      let absent = ErrorMapping.sessionOutcome(
        ErrorFields(domain: ErrorMapping.authorizationDomain, code: ErrorMapping.oauthClientError, description: "State mismatch"), kind: kind)
      guard case .redirect(let none) = absent else { return XCTFail("a missing state is a redirect") }
      XCTAssertNil(none.state)

      let failed = ErrorMapping.sessionOutcome(
        ErrorFields(domain: ErrorMapping.generalDomain, code: ErrorMapping.safariOpenError, description: "Unable to open"), kind: kind)
      guard case .failed(let error) = failed else { return XCTFail("a session error is a failure") }
      XCTAssertEqual(error.code, kind == .authorize ? "authentication_failed" : "end_session_failed")
    }
  }

  /// AppAuth wraps every ASWebAuthenticationSession error as −3. Only canceledLogin (1), or a −3
  /// with no ASWeb error under it, is the person's cancel; a sheet that could not be shown is a
  /// launch failure.
  func testASWebErrorsUnderAUserCancel() {
    func outcome(_ domain: String?, _ code: Int?, _ kind: FlowKind) -> RedirectOutcome {
      ErrorMapping.sessionOutcome(
        ErrorFields(
          domain: ErrorMapping.generalDomain, code: ErrorMapping.userCanceledAuthorizationFlow, description: "AppAuth text",
          underlying: domain.map { _ in "Session text" }, underlyingDomain: domain, underlyingCode: code),
        kind: kind)
    }
    let asweb = ErrorMapping.webAuthenticationSessionDomain
    for kind in [FlowKind.authorize, .logout] {
      for code in [2, 3] {
        guard case .failed(let error) = outcome(asweb, code, kind) else { return XCTFail("ASWeb \(code) is a launch failure") }
        XCTAssertEqual(error.code, kind == .authorize ? "authentication_failed" : "end_session_failed")
        XCTAssertEqual(error.message, "AppAuth text")
        XCTAssertEqual(error.nativeError, "Session text")
      }
      for (domain, code) in [(asweb, 1), (nil, nil), ("NSURLErrorDomain", 2)] as [(String?, Int?)] {
        guard case .userCancelled(let message) = outcome(domain, code, kind) else {
          return XCTFail("\(domain ?? "no underlying error") \(code.map(String.init) ?? "") is a user cancel")
        }
        XCTAssertEqual(message, "AppAuth text")
      }
    }
  }

  /// The codes the iOS core can reject with, besides a provider's OAuth error, are exactly the
  /// fixture codes whose platforms list iOS.
  func testTheIOSCodesAreTheFixtureCodesForIOS() throws {
    let shapes = try XCTUnwrap(loadFixtureJSON("result-shapes.json") as? [String: Any])
    let codes = try XCTUnwrap((shapes["errors"] as? [String: Any])?["codes"] as? [String: [String: Any]])
    let fixtureIOS = Set(try codes.compactMap { code, row in
      try XCTUnwrap(row["platforms"] as? [String], code).contains("ios") ? code : nil
    })
    let ios: Set<String> = [
      ErrorCode.inProgress, ErrorCode.userCancelled, ErrorCode.flowCancelled, ErrorCode.browserNotFound,
      ErrorCode.authenticationError, ErrorCode.authenticationFailed, ErrorCode.endSessionFailed, ErrorCode.configurationError,
      ErrorMapping.serviceConfigurationFetchError, ErrorMapping.tokenExchangeFailed, ErrorMapping.tokenRefreshFailed,
      ErrorMapping.registrationFailed, Revocation.revokeFailed,
    ]
    XCTAssertEqual(ios.sorted(), fixtureIOS.sorted())
  }

  /// A code written inline at a rejection would bypass the list above.
  func testEveryRejectionUsesANamedCode() throws {
    let ios = fixturesDirectory.deletingLastPathComponent().appendingPathComponent("ios")
    let files = try XCTUnwrap(FileManager.default.enumerator(at: ios, includingPropertiesForKeys: nil))
    let inline = try NSRegularExpression(pattern: #"Failure\(code:\s*"|reject\(@?""#)
    var offenders: [String] = []
    var scanned = 0
    for case let file as URL in files where ["swift", "m", "mm"].contains(file.pathExtension) {
      scanned += 1
      for (index, line) in try String(contentsOf: file, encoding: .utf8).components(separatedBy: "\n").enumerated()
      where inline.firstMatch(in: line, range: NSRange(line.startIndex..., in: line)) != nil {
        offenders.append("\(file.lastPathComponent):\(index + 1)")
      }
    }
    XCTAssertGreaterThan(scanned, 0)
    XCTAssertEqual(offenders, [])
  }
}
