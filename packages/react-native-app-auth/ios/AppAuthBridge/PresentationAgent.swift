import AppAuth
#if SWIFT_PACKAGE
// AppAuth-iOS ships its core classes as a separate module under SwiftPM.
import AppAuthCore
#endif
import Foundation

/// Wraps the user agent AppAuth presents with, so the core learns whether the session is
/// showing before any result of it can arrive. AppAuth reports an agent that returns NO as a
/// session error right after this returns; by then the launch has failed and that error is
/// ignored.
final class PresentationAgent: NSObject, OIDExternalUserAgent {
  private let inner: OIDExternalUserAgent
  private let presented: () -> Void
  private let failed: () -> Void
  // The user agent keeps its session weakly; this keeps the one it was given.
  private var session: SheetSession?

  init(_ inner: OIDExternalUserAgent, presented: @escaping () -> Void, failed: @escaping () -> Void) {
    self.inner = inner
    self.presented = presented
    self.failed = failed
  }

  func present(_ request: OIDExternalUserAgentRequest, session: OIDExternalUserAgentSession) -> Bool {
    let sheet = SheetSession(session)
    self.session = sheet
    let opened = inner.present(request, session: sheet)
    if opened { presented() } else { failed() }
    return opened
  }

  func dismiss(animated: Bool, completion: @escaping () -> Void) {
    inner.dismiss(animated: animated, completion: completion)
  }
}

/// The session as the user agent sees it. The browser sheet hands its session every URL with the
/// redirect URL's scheme, after the sheet has closed, and ignores whether the session took it. A
/// URL the session refuses (another path) would leave the flow waiting with nothing on screen, so
/// it ends the flow as a user cancel, as closing the sheet does. The AppDelegate path resumes the
/// session itself, not this one, and keeps waiting on a URL that is not its redirect.
private final class SheetSession: NSObject, OIDExternalUserAgentSession {
  private weak var session: OIDExternalUserAgentSession?

  init(_ session: OIDExternalUserAgentSession) {
    self.session = session
  }

  func cancel() {
    session?.cancel()
  }

  func cancel(completion: (() -> Void)? = nil) {
    session?.cancel(completion: completion)
  }

  func resumeExternalUserAgentFlow(with URL: URL) -> Bool {
    (try? resumeExternalUserAgentFlow(URL)) != nil
  }

  func resumeExternalUserAgentFlow(_ URL: URL) throws {
    guard let session else {
      throw NSError(domain: OIDGeneralErrorDomain, code: OIDErrorCode.invalidAuthorizationFlow.rawValue)
    }
    do {
      try session.resumeExternalUserAgentFlow(URL)
    } catch {
      session.failExternalUserAgentFlowWithError(
        NSError(
          domain: OIDGeneralErrorDomain, code: OIDErrorCode.userCanceledAuthorizationFlow.rawValue,
          userInfo: [
            NSLocalizedDescriptionKey: "The browser sheet closed on a URL that is not the redirect URL.",
            NSUnderlyingErrorKey: error,
          ]))
      throw error
    }
  }

  func failExternalUserAgentFlowWithError(_ error: Error) {
    session?.failExternalUserAgentFlowWithError(error)
  }
}
