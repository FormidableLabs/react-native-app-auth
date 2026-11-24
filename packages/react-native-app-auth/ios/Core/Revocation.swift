import Foundation

/// The RFC 7009 revocation request, on the session `NetworkSession.make` built for the call: no
/// redirect is followed, plain `http://` needs the call's flag, and the timeout is the call's.
/// Foundation only, so macOS tests run it against a stub protocol. `done` runs on the session's
/// delegate queue.
enum Revocation {
  static let revokeFailed = "revoke_failed"
  static let requestFailed = "Token revocation request failed"
  /// Android's HttpConnectionBuilder message for any other scheme.
  static let schemeRefused = "Only http and https connections are permitted"

  static func post(endpoint: String, request: RevokeRequest, session: URLSession, done: @escaping (Settlement) -> Void) {
    guard let url = URL(string: endpoint), ["https", "http"].contains(url.scheme?.lowercased()) else {
      done(.rejected(Failure(code: revokeFailed, message: requestFailed, nativeError: schemeRefused)))
      return
    }
    var post = URLRequest(url: url)
    post.httpMethod = "POST"
    post.setValue("application/x-www-form-urlencoded", forHTTPHeaderField: "Content-Type")
    if request.includeBasicAuth, let secret = request.clientSecret {
      post.setValue(basicAuthorization(clientId: request.clientId, clientSecret: secret), forHTTPHeaderField: "Authorization")
    }
    post.httpBody = Data(body(request).utf8)
    session.dataTask(with: post) { _, response, error in
      done(settlement(response as? HTTPURLResponse, error))
    }.resume()
  }

  static func settlement(_ response: HTTPURLResponse?, _ error: Error?) -> Settlement {
    if let response, error == nil {
      if (200...299).contains(response.statusCode) { return .success(nil) }
      return .rejected(Failure(code: revokeFailed, message: "Token revocation failed with HTTP status \(response.statusCode)"))
    }
    return .rejected(Failure(code: revokeFailed, message: requestFailed, nativeError: error?.localizedDescription))
  }

  /// `token`, then `client_id` when asked: RFC 7009 does not need it, some servers do.
  static func body(_ request: RevokeRequest) -> String {
    let token = "token=\(formEncode(request.tokenToRevoke))"
    return request.sendClientId ? "\(token)&client_id=\(formEncode(request.clientId))" : token
  }

  /// RFC 6749 section 2.3.1, as AppAuth builds the token endpoint's header, so one client presents
  /// the same credentials to both endpoints.
  static func basicAuthorization(clientId: String, clientSecret: String) -> String {
    "Basic " + Data("\(formEncode(clientId)):\(formEncode(clientSecret))".utf8).base64EncodedString()
  }

  /// application/x-www-form-urlencoded as Java's URLEncoder and the 9.x JS wrote it: all but
  /// A-Z a-z 0-9 * - . _ is percent-encoded from UTF-8, and a space is `+`.
  static func formEncode(_ value: String) -> String {
    var out = ""
    for byte in value.utf8 {
      switch byte {
      case UInt8(ascii: "A")...UInt8(ascii: "Z"), UInt8(ascii: "a")...UInt8(ascii: "z"), UInt8(ascii: "0")...UInt8(ascii: "9"),
        UInt8(ascii: "*"), UInt8(ascii: "-"), UInt8(ascii: "."), UInt8(ascii: "_"):
        out.unicodeScalars.append(Unicode.Scalar(byte))
      case UInt8(ascii: " "):
        out += "+"
      default:
        out += String(format: "%%%02X", byte)
      }
    }
    return out
  }
}
