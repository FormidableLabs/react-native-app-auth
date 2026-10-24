import AppAuth
import Foundation

/// Wraps the user agent AppAuth presents with, so the core learns whether the session is
/// showing before any result of it can arrive. AppAuth reports an agent that returns NO as a
/// session error right after this returns; by then the launch has failed and that error is
/// ignored.
final class PresentationAgent: NSObject, OIDExternalUserAgent {
  private let inner: OIDExternalUserAgent
  private let presented: () -> Void
  private let failed: () -> Void

  init(_ inner: OIDExternalUserAgent, presented: @escaping () -> Void, failed: @escaping () -> Void) {
    self.inner = inner
    self.presented = presented
    self.failed = failed
  }

  func present(_ request: OIDExternalUserAgentRequest, session: OIDExternalUserAgentSession) -> Bool {
    let opened = inner.present(request, session: session)
    if opened { presented() } else { failed() }
    return opened
  }

  func dismiss(animated: Bool, completion: @escaping () -> Void) {
    inner.dismiss(animated: animated, completion: completion)
  }
}
