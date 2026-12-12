import XCTest
@testable import RNAppAuthCore

/// Every row of test-fixtures/token-replies.json: the fields AppAuth-iOS parses from the reply, read
/// by the rule both platforms follow, give the row's token type and expiration date, and the token
/// additional parameters keep neither key.
final class TokenRepliesTests: XCTestCase {
  static let now = Date(timeIntervalSince1970: 1_767_225_600)

  /// What `OIDTokenResponse` makes of a reply (`OIDFieldMapping`): a string token field and a number
  /// `expires_in` (as a date from now) go to their fields, any other value, JSON null included, to the
  /// additional parameters.
  static func appAuthFields(_ reply: [String: Any]) -> TokenFields {
    var fields = TokenFields()
    var extra: [String: Any] = [:]
    for (key, value) in reply {
      switch (key, value) {
      case ("access_token", let text as String): fields.accessToken = text
      case ("refresh_token", let text as String): fields.refreshToken = text
      case ("id_token", let text as String): fields.idToken = text
      case ("token_type", let text as String): fields.tokenType = text
      case ("expires_in", let number as NSNumber) where !(value is String):
        fields.accessTokenExpirationDate = now.addingTimeInterval(TimeInterval(number.int64Value))
      default: extra[key] = value
      }
    }
    fields.additionalParameters = extra
    return fields
  }

  func testEveryRowReadsTheSameAsOnAndroid() throws {
    let fixture = try XCTUnwrap(loadFixtureJSON("token-replies.json") as? [String: Any])
    let rows = try XCTUnwrap(fixture["rows"] as? [[String: Any]])
    XCTAssertGreaterThan(rows.count, 0)
    for row in rows {
      let id = try XCTUnwrap(row["id"] as? String)
      let reply = try XCTUnwrap(row["reply"] as? [String: Any])
      let read = Self.appAuthFields(reply).readingReply(at: Self.now)
      for code in [ErrorMapping.tokenExchangeFailed, ErrorMapping.tokenRefreshFailed] {
        let failure = ResultMaps.tokenReplyFailure(read, code: code)
        if let field = row["rejects"] as? String {
          XCTAssertEqual(failure?.code, code, id)
          XCTAssertEqual(failure?.message, "The token response has no valid \(field)", id)
          XCTAssertNil(failure?.nativeError, id)
        } else {
          XCTAssertNil(failure, id)
        }
      }
      if row["rejects"] != nil { continue }
      XCTAssertEqual(read.tokenType, row["tokenType"] as? String, id)
      let seconds = (row["expiresInSeconds"] as? NSNumber).map { TimeInterval($0.int64Value) }
      XCTAssertEqual(read.accessTokenExpirationDate, seconds.map { Self.now.addingTimeInterval($0) }, id)
      let map = ResultMaps.refresh(read)
      XCTAssertEqual(map["tokenType"] as? String, row["tokenType"] as? String, id)
      let extra = try XCTUnwrap(map["additionalParameters"] as? [String: String], id)
      XCTAssertNil(extra["token_type"], id)
      XCTAssertNil(extra["expires_in"], id)
      if row.keys.contains("refreshToken") {
        XCTAssertEqual(map["refreshToken"] as? String, row["refreshToken"] as? String, id)
        if !(row["refreshToken"] is String) { XCTAssertNil(map["refreshToken"], id) }
        XCTAssertNil(extra["refresh_token"], id)
      }
    }
  }
}
