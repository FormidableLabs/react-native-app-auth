import Foundation

/// The URLSession of one network call: that call's headers and timeout, and no HTTP redirects.
/// Session headers go on every request of the session, and a 307 or 308 re-sends the body (the
/// code, `code_verifier`, refresh token or client secret), so a followed redirect would hand them
/// to another host (#1142). AppAuth then reports the 3xx as a non-200 response, as on Android.
public enum NetworkSession {
  /// `configuration` is the default configuration, or a test's with a stub protocol.
  public static func make(_ connection: ConnectionOptions, configuration: URLSessionConfiguration = .default) -> URLSession {
    configuration.httpAdditionalHeaders = connection.headers
    configuration.timeoutIntervalForRequest = connection.timeout
    // The session keeps its delegate until `finishTasksAndInvalidate()`.
    return URLSession(configuration: configuration, delegate: RedirectRefusal(), delegateQueue: nil)
  }
}

final class RedirectRefusal: NSObject, URLSessionTaskDelegate {
  func urlSession(
    _ session: URLSession, task: URLSessionTask, willPerformHTTPRedirection response: HTTPURLResponse,
    newRequest request: URLRequest, completionHandler: @escaping (URLRequest?) -> Void
  ) {
    completionHandler(nil)
  }
}
