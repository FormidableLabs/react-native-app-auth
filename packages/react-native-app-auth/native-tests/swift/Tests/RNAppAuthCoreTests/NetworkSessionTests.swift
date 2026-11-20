import XCTest
@testable import RNAppAuthCore

/// A provider that answers every request on `https://idp.example` with a 307 to
/// `https://elsewhere.example`, and records each request it is asked to load.
private final class RedirectingStub: URLProtocol {
  nonisolated(unsafe) static var requests: [URLRequest] = []

  override class func canInit(with request: URLRequest) -> Bool { true }
  override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }

  override func startLoading() {
    RedirectingStub.requests.append(request)
    let url = request.url!
    if url.host == "idp.example" {
      let target = URL(string: "https://elsewhere.example\(url.path)")!
      let response = HTTPURLResponse(url: url, statusCode: 307, httpVersion: "HTTP/1.1", headerFields: ["Location": target.absoluteString])!
      var next = request
      next.url = target
      client?.urlProtocol(self, wasRedirectedTo: next, redirectResponse: response)
      // When the redirect is refused, the 307 is the task's response.
      client?.urlProtocol(self, didReceive: response, cacheStoragePolicy: .notAllowed)
      client?.urlProtocolDidFinishLoading(self)
    } else {
      let response = HTTPURLResponse(url: url, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: nil)!
      client?.urlProtocol(self, didReceive: response, cacheStoragePolicy: .notAllowed)
      client?.urlProtocol(self, didLoad: Data("{}".utf8))
      client?.urlProtocolDidFinishLoading(self)
    }
  }

  override func stopLoading() {}
}

/// The session every iOS network call uses (discovery, token, refresh, registration) refuses HTTP
/// redirects, as Android's connections do, so a call's headers and body never reach another host.
final class NetworkSessionTests: XCTestCase {
  override func setUp() {
    super.setUp()
    RedirectingStub.requests = []
  }

  func testATokenRequestIsNotSentOnToTheRedirectTarget() throws {
    let configuration = URLSessionConfiguration.ephemeral
    configuration.protocolClasses = [RedirectingStub.self]
    let session = NetworkSession.make(ConnectionOptions(headers: ["x-api-key": "secret"], timeout: 5), configuration: configuration)
    defer { session.finishTasksAndInvalidate() }

    var request = URLRequest(url: URL(string: "https://idp.example/token")!)
    request.httpMethod = "POST"
    request.httpBody = Data("code=abc&code_verifier=xyz".utf8)
    let done = expectation(description: "task completes")
    var status: Int?
    session.dataTask(with: request) { _, response, _ in
      status = (response as? HTTPURLResponse)?.statusCode
      done.fulfill()
    }.resume()
    wait(for: [done], timeout: 5)

    XCTAssertEqual(RedirectingStub.requests.map { $0.url?.host }, ["idp.example"])
    XCTAssertEqual(RedirectingStub.requests.first?.value(forHTTPHeaderField: "x-api-key"), "secret")
    XCTAssertEqual(status, 307)
  }
}
