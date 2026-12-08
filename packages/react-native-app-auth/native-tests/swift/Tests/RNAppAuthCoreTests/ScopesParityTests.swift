import XCTest
@testable import RNAppAuthCore

/// Authorize reads `scopes` as optional on both platforms: Android's parser does the same.
final class ScopesParityTests: XCTestCase {
  private let authorize: [String: Any] = [
    "issuer": "https://issuer.example", "clientId": "client-id", "redirectUrl": "com.example:/cb",
  ]

  func testAuthorizeWithoutScopesParsesAsNoScopes() throws {
    XCTAssertEqual(try RequestParser.parseAuthorize(authorize).scopes, [])
  }

  func testAuthorizeWithNullScopesParsesAsNoScopes() throws {
    var request = authorize
    request["scopes"] = NSNull()
    XCTAssertEqual(try RequestParser.parseAuthorize(request).scopes, [])
  }
}
