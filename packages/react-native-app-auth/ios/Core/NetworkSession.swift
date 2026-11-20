import Foundation

/// The URLSession of one network call: that call's headers and timeout, no HTTP redirects, and no
/// plain `http://` unless the call allows it.
/// Session headers go on every request of the session, and a 307 or 308 re-sends the body (the
/// code, `code_verifier`, refresh token or client secret), so a followed redirect would hand them
/// to another host (#1142). AppAuth then reports the 3xx as a non-200 response, as on Android.
public enum NetworkSession {
  /// `configuration` is the default configuration, or a test's with a stub protocol.
  public static func make(_ connection: ConnectionOptions, configuration: URLSessionConfiguration = .default) -> URLSession {
    configuration.httpAdditionalHeaders = connection.headers
    configuration.timeoutIntervalForRequest = connection.timeout
    if !connection.allowInsecureHttp {
      configuration.protocolClasses = [InsecureHttpRefusal.self] + (configuration.protocolClasses ?? [])
    }
    // The session keeps its delegate until `finishTasksAndInvalidate()`.
    return URLSession(configuration: configuration, delegate: RedirectRefusal(), delegateQueue: nil)
  }
}

/// Android's HttpConnectionBuilder rule, with its message: a plain `http://` request fails before it
/// is sent. AppAuth reports it as a network error, so the call rejects with its own code
/// (`service_configuration_fetch_error` for discovery) and the message is `error.nativeError`.
final class InsecureHttpRefusal: URLProtocol {
  static let message = "Only https connections are permitted; set dangerouslyAllowInsecureHttpRequests to allow http"

  override class func canInit(with request: URLRequest) -> Bool {
    request.url?.scheme?.lowercased() == "http"
  }

  override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }

  override func startLoading() {
    let error = NSError(
      domain: NSURLErrorDomain, code: NSURLErrorAppTransportSecurityRequiresSecureConnection,
      userInfo: [NSLocalizedDescriptionKey: Self.message, NSURLErrorFailingURLErrorKey: request.url as Any])
    client?.urlProtocol(self, didFailWithError: error)
  }

  override func stopLoading() {}
}

final class RedirectRefusal: NSObject, URLSessionTaskDelegate {
  func urlSession(
    _ session: URLSession, task: URLSessionTask, willPerformHTTPRedirection response: HTTPURLResponse,
    newRequest request: URLRequest, completionHandler: @escaping (URLRequest?) -> Void
  ) {
    completionHandler(nil)
  }
}
