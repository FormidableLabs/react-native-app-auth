import Foundation
import UIKit

/// The Swift side of the module. `RNAppAuth.mm` hands each request to it as the dictionary the
/// TurboModule received, with plain resolve and reject blocks, so no React Native type reaches Swift.
/// A rejection carries its code, its message and the native error's cause, if any.
///
/// Thread confinement: main actor only. The module's method queue is the main queue.
@MainActor
@objc(RNAppAuthCoreBridge)
public final class RNAppAuthCoreBridge: NSObject {
  public typealias Resolve = (Any?) -> Void
  public typealias Reject = (_ code: String, _ message: String?, _ nativeError: String?) -> Void

  private let platform: AppAuthPlatform
  private let core: AppAuthCore

  /// `presenter` returns the view controller to present from, or nil without a foreground window.
  /// `redirectForwarding` makes the module the redirect receiver and returns whether the AppDelegate
  /// (`RNAppAuthAuthorizationFlowManager`) or an Expo AppDelegate subscriber forwards redirects.
  @objc(initWithPresenter:redirectForwarding:)
  public init(presenter: @escaping () -> UIViewController?, redirectForwarding: @escaping () -> Bool) {
    platform = AppAuthPlatform(presenter: presenter, redirectForwarding: redirectForwarding)
    core = AppAuthCore(platform: platform)
    super.init()
    // A scene app gets its redirect URL before it becomes active. Without scenes, that order is not
    // established, so a custom-browser flow there settles only through its redirect or cancel().
    guard Bundle.main.object(forInfoDictionaryKey: "UIApplicationSceneManifest") != nil else { return }
    let center = NotificationCenter.default
    center.addObserver(
      self, selector: #selector(applicationDidEnterBackground), name: UIApplication.didEnterBackgroundNotification, object: nil)
    center.addObserver(
      self, selector: #selector(applicationDidBecomeActive), name: UIApplication.didBecomeActiveNotification, object: nil)
  }

  @objc private func applicationDidEnterBackground() {
    core.applicationDidEnterBackground()
  }

  @objc private func applicationDidBecomeActive() {
    core.applicationDidBecomeActive()
  }

  @objc public func authorize(_ request: [String: Any], resolve: @escaping Resolve, reject: @escaping Reject) {
    run(request, RequestParser.parseAuthorize, resolve, reject) { core, parsed, reply in core.authorize(parsed, reply: reply) }
  }

  @objc public func refresh(_ request: [String: Any], resolve: @escaping Resolve, reject: @escaping Reject) {
    run(request, RequestParser.parseRefresh, resolve, reject) { core, parsed, reply in core.refresh(parsed, reply: reply) }
  }

  @objc public func registerClient(_ request: [String: Any], resolve: @escaping Resolve, reject: @escaping Reject) {
    run(request, RequestParser.parseRegister, resolve, reject) { core, parsed, reply in core.register(parsed, reply: reply) }
  }

  @objc public func revoke(_ request: [String: Any], resolve: @escaping Resolve, reject: @escaping Reject) {
    run(request, RequestParser.parseRevoke, resolve, reject) { core, parsed, reply in core.revoke(parsed, reply: reply) }
  }

  @objc public func logout(_ request: [String: Any], resolve: @escaping Resolve, reject: @escaping Reject) {
    run(request, RequestParser.parseLogout, resolve, reject) { core, parsed, reply in core.logout(parsed, reply: reply) }
  }

  @objc(cancelWithResolve:)
  public func cancel(resolve: @escaping Resolve) {
    core.cancel { Self.settle($0, resolve, { _, _, _ in }) }
  }

  /// A URL from the AppDelegate. True when the live flow's session accepted it: a URL with the live
  /// launch's `state` settles the flow, and a URL with no `state` to the flow's redirect URL rejects
  /// it. False, and the app may handle the URL, when no flow waits for a redirect, when the URL's
  /// `state` is another launch's or repeated, or when AppAuth finds it is not the flow's redirect
  /// URL (an app link without `state`, say).
  @objc(resumeExternalUserAgentFlowWithURL:)
  public func resumeExternalUserAgentFlow(with url: URL) -> Bool {
    guard let state = core.redirectTarget(for: url) else { return false }
    return platform.resume(url, state: state)
  }

  /// The module is going away (a JS reload): closes the live session and settles nothing.
  @objc public func invalidate() {
    core.invalidate()
  }

  private func run<Request>(
    _ request: [String: Any], _ parse: ([String: Any]) throws -> Request, _ resolve: @escaping Resolve,
    _ reject: @escaping Reject, _ call: (AppAuthCore, Request, @escaping AppAuthCore.Reply) -> Void
  ) {
    let parsed: Request
    do {
      parsed = try parse(request)
    } catch let error as RequestError {
      Self.settle(.rejected(error.failure), resolve, reject)
      return
    } catch {
      Self.settle(.rejected(Failure(code: ErrorCode.configurationError, message: "\(error)")), resolve, reject)
      return
    }
    call(core, parsed) { Self.settle($0, resolve, reject) }
  }

  private static func settle(_ settlement: Settlement, _ resolve: Resolve, _ reject: Reject) {
    switch settlement {
    case .success(let value): resolve(value)
    case .rejected(let failure): reject(failure.code, failure.message, failure.nativeError)
    }
  }
}
