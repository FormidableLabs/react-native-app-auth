import AppAuth
import Foundation

/// The Swift side of the module. `RNAppAuth.mm` hands each request to it as a dictionary, with
/// plain resolve and reject blocks, so no React Native type reaches Swift.
@MainActor
@objc(RNAppAuthCoreBridge)
public final class RNAppAuthCoreBridge: NSObject {
  @objc public func prefetchConfiguration(
    _ request: [String: Any],
    resolve: @escaping (Any?) -> Void
  ) {
    // Nothing to prefetch on iOS. The JS API resolves false without calling this.
    _ = OIDScopeUtilities.self
    resolve(false)
  }
}
