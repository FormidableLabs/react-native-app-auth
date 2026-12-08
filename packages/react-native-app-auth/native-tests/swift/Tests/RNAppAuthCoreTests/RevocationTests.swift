import XCTest
@testable import RNAppAuthCore

/// A provider for the revocation tests. `https://idp.example` answers 307 to
/// `https://elsewhere.example`; `https://down.example` fails to connect; `https://slow.example`
/// never answers; every other host answers `status`. Records each request it is asked to load.
private final class RevocationStub: URLProtocol {
  struct Received {
    let request: URLRequest
    let body: String
  }

  nonisolated(unsafe) static var received: [Received] = []
  nonisolated(unsafe) static var status = 200

  override class func canInit(with request: URLRequest) -> Bool { true }
  override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }

  override func startLoading() {
    RevocationStub.received.append(Received(request: request, body: Self.body(of: request)))
    let url = request.url!
    switch url.host {
    case "idp.example":
      let target = URL(string: "https://elsewhere.example\(url.path)")!
      let response = HTTPURLResponse(url: url, statusCode: 307, httpVersion: "HTTP/1.1", headerFields: ["Location": target.absoluteString])!
      var next = request
      next.url = target
      client?.urlProtocol(self, wasRedirectedTo: next, redirectResponse: response)
      client?.urlProtocol(self, didReceive: response, cacheStoragePolicy: .notAllowed)
      client?.urlProtocolDidFinishLoading(self)
    case "down.example":
      client?.urlProtocol(
        self,
        didFailWithError: NSError(
          domain: NSURLErrorDomain, code: NSURLErrorCannotConnectToHost,
          userInfo: [NSLocalizedDescriptionKey: "Could not connect to the server."]))
    case "slow.example":
      break
    default:
      let response = HTTPURLResponse(url: url, statusCode: Self.status, httpVersion: "HTTP/1.1", headerFields: nil)!
      client?.urlProtocol(self, didReceive: response, cacheStoragePolicy: .notAllowed)
      client?.urlProtocolDidFinishLoading(self)
    }
  }

  override func stopLoading() {}

  /// URLSession hands a protocol the body as a stream.
  private static func body(of request: URLRequest) -> String {
    if let body = request.httpBody { return String(decoding: body, as: UTF8.self) }
    guard let stream = request.httpBodyStream else { return "" }
    stream.open()
    defer { stream.close() }
    var data = Data()
    var buffer = [UInt8](repeating: 0, count: 1024)
    while stream.hasBytesAvailable {
      let count = stream.read(&buffer, maxLength: buffer.count)
      if count <= 0 { break }
      data.append(buffer, count: count)
    }
    return String(decoding: data, as: UTF8.self)
  }
}

/// The RFC 7009 request on the session every iOS network call uses: no redirect followed, plain
/// http only with the flag, the call's timeout. Same vectors as Android's RevocationTest and the
/// 9.x JS revoke.
final class RevocationTests: XCTestCase {
  override func setUp() {
    super.setUp()
    RevocationStub.received = []
    RevocationStub.status = 200
  }

  private func request(
    clientId: String = "fixture-client", clientSecret: String? = nil, token: String = "fixture-token",
    sendClientId: Bool = false, includeBasicAuth: Bool = false
  ) -> RevokeRequest {
    RevokeRequest(
      issuer: nil, revocationEndpoint: nil, clientId: clientId, clientSecret: clientSecret, tokenToRevoke: token,
      sendClientId: sendClientId, includeBasicAuth: includeBasicAuth)
  }

  private func post(
    _ endpoint: String = "https://revoke.example/oauth/revoke", request: RevokeRequest? = nil, insecure: Bool = false,
    timeout: TimeInterval = 5
  ) -> Settlement? {
    let configuration = URLSessionConfiguration.ephemeral
    configuration.protocolClasses = [RevocationStub.self]
    let session = NetworkSession.make(
      ConnectionOptions(headers: [:], timeout: timeout, allowInsecureHttp: insecure), configuration: configuration)
    defer { session.finishTasksAndInvalidate() }
    let done = expectation(description: "revoke settles")
    var result: Settlement?
    Revocation.post(endpoint: endpoint, request: request ?? self.request(), session: session) { settlement in
      result = settlement
      done.fulfill()
    }
    wait(for: [done], timeout: 10)
    return result
  }

  private func failure(_ settlement: Settlement?) -> Failure? {
    if case .rejected(let failure) = settlement { return failure }
    return nil
  }

  private func resolvedNull(_ settlement: Settlement?) -> Bool {
    if case .success(let value) = settlement { return value == nil }
    return false
  }

  func testAPostWithTheFormBodyResolvesNull() throws {
    XCTAssertTrue(resolvedNull(post()))
    XCTAssertEqual(RevocationStub.received.map { $0.request.url?.absoluteString }, ["https://revoke.example/oauth/revoke"])
    let received = try XCTUnwrap(RevocationStub.received.first)
    XCTAssertEqual(received.request.httpMethod, "POST")
    XCTAssertEqual(received.request.value(forHTTPHeaderField: "Content-Type"), "application/x-www-form-urlencoded")
    XCTAssertNil(received.request.value(forHTTPHeaderField: "Authorization"))
    XCTAssertEqual(received.body, "token=fixture-token")
  }

  func testEveryTwoHundredResolves() {
    for status in [200, 201, 204, 299] {
      RevocationStub.status = status
      XCTAssertTrue(resolvedNull(post()), "\(status)")
    }
  }

  func testAnyOtherStatusRejectsWithRevokeFailedNamingIt() {
    for status in [301, 302, 303, 307, 308, 400, 401, 503] {
      RevocationStub.status = status
      XCTAssertEqual(
        failure(post()), Failure(code: "revoke_failed", message: "Token revocation failed with HTTP status \(status)"), "\(status)")
    }
  }

  func testARedirectIsNotFollowedSoTheTokenStaysWithTheFirstHost() {
    let settlement = post("https://idp.example/revoke", request: request(clientSecret: "s", includeBasicAuth: true))
    XCTAssertEqual(failure(settlement), Failure(code: "revoke_failed", message: "Token revocation failed with HTTP status 307"))
    XCTAssertEqual(RevocationStub.received.map { $0.request.url?.host }, ["idp.example"])
  }

  func testFormValuesAreEncodedAsTheJsRevokeEncodedThem() {
    _ = post(
      request: request(
        clientId: "fixture+client&other=value% café", token: "fixture+token&other=value% !'()~ café", sendClientId: true))
    XCTAssertEqual(
      RevocationStub.received.map(\.body),
      ["token=fixture%2Btoken%26other%3Dvalue%25+%21%27%28%29%7E+caf%C3%A9&client_id=fixture%2Bclient%26other%3Dvalue%25+caf%C3%A9"])
  }

  func testBasicAuthenticationIsSentOnlyWhenRequested() {
    _ = post(request: request(clientSecret: "fixture-secret", includeBasicAuth: true))
    _ = post(request: request(clientSecret: "fixture-secret", includeBasicAuth: false))
    _ = post(request: request(clientSecret: nil, includeBasicAuth: true))
    XCTAssertEqual(
      RevocationStub.received.map { $0.request.value(forHTTPHeaderField: "Authorization") },
      ["Basic Zml4dHVyZS1jbGllbnQ6Zml4dHVyZS1zZWNyZXQ=", nil, nil])
    XCTAssertEqual(RevocationStub.received.map(\.body), Array(repeating: "token=fixture-token", count: 3))
  }

  func testTheBasicHeaderFormEncodesIdAndSecretBeforeBase64() {
    let vectors = [
      ("fixture-client", "fixture-secret", "Zml4dHVyZS1jbGllbnQ6Zml4dHVyZS1zZWNyZXQ="),
      ("fixture-client", "a+b/c=d%e&f g~é", "Zml4dHVyZS1jbGllbnQ6YSUyQmIlMkZjJTNEZCUyNWUlMjZmK2clN0UlQzMlQTk="),
      ("client id*-._", "sécret:€😀", "Y2xpZW50K2lkKi0uXzpzJUMzJUE5Y3JldCUzQSVFMiU4MiVBQyVGMCU5RiU5OCU4MA=="),
    ]
    for (clientId, secret, encoded) in vectors {
      XCTAssertEqual(Revocation.basicAuthorization(clientId: clientId, clientSecret: secret), "Basic \(encoded)")
    }
  }

  func testPlainHttpWithoutTheFlagIsRefusedBeforeAnyRequest() {
    XCTAssertEqual(
      failure(post("http://revoke.example/revoke")),
      Failure(
        code: "revoke_failed", message: "Token revocation request failed",
        nativeError: "Only https connections are permitted; set dangerouslyAllowInsecureHttpRequests to allow http"))
    XCTAssertEqual(RevocationStub.received.count, 0)
    XCTAssertTrue(resolvedNull(post("http://revoke.example/revoke", insecure: true)))
    XCTAssertEqual(RevocationStub.received.count, 1)
  }

  func testOtherSchemesAndNonUrlsAreRefusedBeforeAnyRequest() {
    for endpoint in ["ftp://revoke.example/revoke", "file:///etc/hosts", "not a url", ""] {
      XCTAssertEqual(
        failure(post(endpoint, insecure: true)),
        Failure(
          code: "revoke_failed", message: "Token revocation request failed",
          nativeError: "Only http and https connections are permitted"), endpoint)
    }
    XCTAssertEqual(RevocationStub.received.count, 0)
  }

  func testANetworkFailureRejectsWithTheNativeMessage() {
    XCTAssertEqual(
      failure(post("https://down.example/revoke")),
      Failure(code: "revoke_failed", message: "Token revocation request failed", nativeError: "Could not connect to the server."))
  }

  func testTheCallsTimeoutBoundsTheRequest() {
    let started = Date()
    let rejected = failure(post("https://slow.example/revoke", timeout: 1))
    XCTAssertEqual(rejected?.code, "revoke_failed")
    XCTAssertEqual(rejected?.message, "Token revocation request failed")
    XCTAssertNotNil(rejected?.nativeError)
    XCTAssertLessThan(Date().timeIntervalSince(started), 5)
  }
}
