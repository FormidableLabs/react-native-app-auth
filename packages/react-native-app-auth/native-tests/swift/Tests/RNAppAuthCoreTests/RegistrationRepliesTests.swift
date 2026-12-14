import XCTest
@testable import RNAppAuthCore

/// The rows of test-fixtures/registration-replies.json that iOS checks itself: the fields AppAuth-iOS
/// parses from the reply give a result with the row's `clientId`, or the registration_failed
/// rejection. Rows marked `iosAppAuth` fail inside AppAuth-iOS, before these fields exist.
final class RegistrationRepliesTests: XCTestCase {
  /// What `OIDRegistrationResponse` makes of a reply (`OIDFieldMapping`): a string `client_id` goes
  /// to its field, any other value, JSON null included, to the additional parameters.
  static func appAuthFields(_ reply: [String: Any]) -> RegistrationFields {
    var fields = RegistrationFields()
    var extra: [String: Any] = [:]
    for (key, value) in reply {
      switch (key, value) {
      case ("client_id", let text as String): fields.clientId = text
      case ("client_secret", let text as String): fields.clientSecret = text
      case ("registration_access_token", let text as String): fields.registrationAccessToken = text
      case ("registration_client_uri", let text as String): fields.registrationClientUri = text
      case ("client_secret_expires_at", let number as NSNumber):
        fields.clientSecretExpiresAt = Date(timeIntervalSince1970: number.doubleValue)
      default: extra[key] = value
      }
    }
    fields.additionalParameters = extra
    return fields
  }

  func testEveryRowIosChecksReadsTheSameAsOnAndroid() throws {
    let fixture = try XCTUnwrap(loadFixtureJSON("registration-replies.json") as? [String: Any])
    let rows = try XCTUnwrap(fixture["rows"] as? [[String: Any]])
    XCTAssertGreaterThan(rows.count, 0)
    for row in rows where row["iosAppAuth"] as? Bool != true {
      let id = try XCTUnwrap(row["id"] as? String)
      let fields = Self.appAuthFields(try XCTUnwrap(row["reply"] as? [String: Any]))
      let failure = ResultMaps.registrationFailure(fields)
      if let field = row["rejects"] as? String {
        XCTAssertEqual(failure?.code, ErrorMapping.registrationFailed, id)
        XCTAssertEqual(failure?.message, "The registration response has no valid \(field)", id)
        XCTAssertNil(failure?.nativeError, id)
      } else {
        XCTAssertNil(failure, id)
        XCTAssertEqual(ResultMaps.register(fields)["clientId"] as? String, row["clientId"] as? String, id)
      }
    }
  }
}
