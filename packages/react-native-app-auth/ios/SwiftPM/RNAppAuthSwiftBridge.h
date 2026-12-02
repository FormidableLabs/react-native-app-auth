// Swift Package Manager only (the podspec excludes this folder). The pod compiles RNAppAuth.mm in the
// same module as the Swift core, and the .mm imports react_native_app_auth-Swift.h there instead.
#import <UIKit/UIKit.h>

NS_ASSUME_NONNULL_BEGIN

typedef void (^RNAppAuthCoreResolveBlock)(id _Nullable value);
typedef void (^RNAppAuthCoreRejectBlock)(NSString *code, NSString *_Nullable message,
                                         NSString *_Nullable nativeError);

/*! @brief The methods of RNAppAuthCoreBridge (ios/AppAuthBridge/RNAppAuthCoreBridge.swift) that
        RNAppAuth.mm calls.
 */
@protocol RNAppAuthCoreBridging <NSObject>
- (void)authorize:(NSDictionary<NSString *, id> *)request
          resolve:(RNAppAuthCoreResolveBlock)resolve
           reject:(RNAppAuthCoreRejectBlock)reject;
- (void)refresh:(NSDictionary<NSString *, id> *)request
        resolve:(RNAppAuthCoreResolveBlock)resolve
         reject:(RNAppAuthCoreRejectBlock)reject;
- (void)registerClient:(NSDictionary<NSString *, id> *)request
               resolve:(RNAppAuthCoreResolveBlock)resolve
                reject:(RNAppAuthCoreRejectBlock)reject;
- (void)revoke:(NSDictionary<NSString *, id> *)request
       resolve:(RNAppAuthCoreResolveBlock)resolve
        reject:(RNAppAuthCoreRejectBlock)reject;
- (void)logout:(NSDictionary<NSString *, id> *)request
       resolve:(RNAppAuthCoreResolveBlock)resolve
        reject:(RNAppAuthCoreRejectBlock)reject;
- (void)cancelWithResolve:(RNAppAuthCoreResolveBlock)resolve;
- (BOOL)resumeExternalUserAgentFlowWithURL:(NSURL *)url;
- (void)invalidate;
@end

/*! @brief Makes the Swift core: RNAppAuthCoreBridge's initWithPresenter:redirectForwarding:.
 */
FOUNDATION_EXPORT id<RNAppAuthCoreBridging> RNAppAuthMakeCoreBridge(
    UIViewController *_Nullable (^presenter)(void), BOOL (^redirectForwarding)(void));

NS_ASSUME_NONNULL_END
