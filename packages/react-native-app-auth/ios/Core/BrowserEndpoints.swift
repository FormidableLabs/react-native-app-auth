import Foundation

/// The pages a flow opens in the browser, `authorizationEndpoint` and `endSessionEndpoint`, whether
/// the app passed them or discovery found them, must use https; http only with
/// `dangerouslyAllowInsecureHttpRequests`. Android applies the same rule (BrowserEndpoints.kt).
enum BrowserEndpoints {
  static func failure(_ endpoint: String?, name: String, allowInsecureHttp: Bool) -> Failure? {
    guard let endpoint else { return nil }
    let scheme = endpoint.range(of: ":").map { endpoint[..<$0.lowerBound].lowercased() } ?? ""
    if scheme == "https" || (scheme == "http" && allowInsecureHttp) { return nil }
    return Failure(
      code: ErrorCode.configurationError,
      message: "\(name) \(endpoint) must use https; set dangerouslyAllowInsecureHttpRequests to allow http")
  }

  static func require(
    _ result: ConfigurationResult, _ endpoint: (ServiceConfig) -> String?, name: String, allowInsecureHttp: Bool
  ) -> ConfigurationResult {
    guard case .found(let configuration) = result,
      let failure = failure(endpoint(configuration), name: name, allowInsecureHttp: allowInsecureHttp)
    else { return result }
    return .failed(failure)
  }
}
