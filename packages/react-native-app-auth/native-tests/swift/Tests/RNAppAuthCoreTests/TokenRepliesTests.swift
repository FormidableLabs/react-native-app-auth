import XCTest
@testable import RNAppAuthCore

/// Every row of test-fixtures/token-replies.json: the fields AppAuth-iOS parses from the reply, read
/// by the rule both platforms follow, give the row's token type and expiration date, and the token
/// additional parameters keep neither key.
final class TokenRepliesTests: XCTestCase {
  static let now = Date(timeIntervalSince1970: 1_767_225_600)

  /// What `OIDTokenResponse` makes of a reply: a string `token_type` and a number `expires_in` (as a
  /// date from now) go to their fields, any other value to the additional parameters.
  static func appAuthFields(_ reply: [String: Any]) -> TokenFields {
    var fields = TokenFields(accessToken: reply["access_token"] as? String)
    var extra: [String: Any] = [:]
    for (key, value) in reply where key != "access_token" {
      switch (key, value) {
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
      XCTAssertEqual(read.tokenType, row["tokenType"] as? String, id)
      let seconds = (row["expiresInSeconds"] as? NSNumber).map { TimeInterval($0.int64Value) }
      XCTAssertEqual(read.accessTokenExpirationDate, seconds.map { Self.now.addingTimeInterval($0) }, id)
      let map = ResultMaps.refresh(read)
      XCTAssertEqual(map["tokenType"] as? String, row["tokenType"] as? String, id)
      let extra = try XCTUnwrap(map["additionalParameters"] as? [String: String], id)
      XCTAssertNil(extra["token_type"], id)
      XCTAssertNil(extra["expires_in"], id)
    }
  }
}
