#import "RNAppAuth.h"
#import <React/RCTInvalidating.h>
#import "RNAppAuthPresentation.h"
#import "RNAppAuthRedirects.h"
#import <RNAppAuthSpec/RNAppAuthSpec.h>
#ifdef SWIFT_PACKAGE
#import "SwiftPM/RNAppAuthSwiftBridge.h"
typedef id<RNAppAuthCoreBridging> RNAppAuthCoreRef;
#else
#if __has_include(<react_native_app_auth/react_native_app_auth-Swift.h>)
#import <react_native_app_auth/react_native_app_auth-Swift.h>
#else
#import "react_native_app_auth-Swift.h"
#endif
typedef RNAppAuthCoreBridge *RNAppAuthCoreRef;
#endif

// The TurboModule spec is adopted here rather than in RNAppAuth.h, so the header imports without C++.
// Each spec method hands its request, as the dictionary from src/requests.ts, to the Swift core
// (ios/Core, behind ios/AppAuthBridge), which reads it, runs the call and settles the promise.
@interface RNAppAuth()<RNAppAuthAuthorizationFlowManagerDelegate, NativeRNAppAuthSpec, RCTInvalidating>
@end

/*! @brief Rejects with the code and message, and the native error's cause as userInfo.nativeError,
    which the JS API lifts to error.nativeError.
 */
static void RNAppAuthReject(RCTPromiseRejectBlock reject, NSString *code, NSString *_Nullable message,
                            NSString *_Nullable nativeError) {
    NSError *error = nil;
    if (nativeError != nil) {
        error = [NSError errorWithDomain:@"RNAppAuth" code:0 userInfo:@{@"nativeError": nativeError}];
    }
    reject(code, message, error);
}

@implementation RNAppAuth {
    RNAppAuthCoreRef _core;
}

RCT_EXPORT_MODULE(RNAppAuth)

- (dispatch_queue_t)methodQueue
{
    return dispatch_get_main_queue();
}

- (std::shared_ptr<facebook::react::TurboModule>)getTurboModule:
    (const facebook::react::ObjCTurboModule::InitParams &)params
{
    return std::make_shared<facebook::react::NativeRNAppAuthSpecJSI>(params);
}

/*! @brief The Swift core, made on the main queue on first use.
 */
- (RNAppAuthCoreRef)core
{
    if (_core == nil) {
        __weak RNAppAuth *weakSelf = self;
        UIViewController * (^presenter)(void) = ^UIViewController * {
            return RNAppAuthPresentingViewController(UIApplication.sharedApplication);
        };
        BOOL (^redirectForwarding)(void) = ^BOOL {
            // Looked up per launch. A forwarding AppDelegate or an Expo AppDelegate subscriber
            // passes the redirect of a custom browser to this module; the default path needs neither.
            RNAppAuth *module = weakSelf;
            return module != nil && RNAppAuthRouteRedirectsTo(module, UIApplication.sharedApplication.delegate);
        };
#ifdef SWIFT_PACKAGE
        _core = RNAppAuthMakeCoreBridge(presenter, redirectForwarding);
#else
        _core = [[RNAppAuthCoreBridge alloc] initWithPresenter:presenter redirectForwarding:redirectForwarding];
#endif
    }
    return _core;
}

- (BOOL)resumeExternalUserAgentFlowWithURL:(NSURL *)url
{
    return [_core resumeExternalUserAgentFlowWithURL:url];
}

- (void)invalidate
{
    // A JS reload: the core closes the live session and settles nothing.
    void (^invalidate)(void) = ^{
        [self->_core invalidate];
        self->_core = nil;
    };
    if (NSThread.isMainThread) {
        invalidate();
    } else {
        dispatch_async(dispatch_get_main_queue(), invalidate);
    }
}

#pragma mark - NativeRNAppAuthSpec

- (void)prefetchConfiguration:(NSDictionary *)request
                      resolve:(RCTPromiseResolveBlock)resolve
                       reject:(RCTPromiseRejectBlock)reject
{
    // Nothing to prefetch on iOS. The JS API resolves false without calling this.
    resolve(@NO);
}

- (void)registerClient:(NSDictionary *)request
               resolve:(RCTPromiseResolveBlock)resolve
                reject:(RCTPromiseRejectBlock)reject
{
    [self.core registerClient:request resolve:resolve reject:^(NSString *code, NSString *message, NSString *nativeError) {
        RNAppAuthReject(reject, code, message, nativeError);
    }];
}

- (void)authorize:(NSDictionary *)request
          resolve:(RCTPromiseResolveBlock)resolve
           reject:(RCTPromiseRejectBlock)reject
{
    [self.core authorize:request resolve:resolve reject:^(NSString *code, NSString *message, NSString *nativeError) {
        RNAppAuthReject(reject, code, message, nativeError);
    }];
}

- (void)resumePendingAuthorize:(NSDictionary *)request
                       resolve:(RCTPromiseResolveBlock)resolve
                        reject:(RCTPromiseRejectBlock)reject
{
    // Only Android can orphan an authorization result. The JS API resolves null without calling this.
    resolve(nil);
}

- (void)refresh:(NSDictionary *)request
        resolve:(RCTPromiseResolveBlock)resolve
         reject:(RCTPromiseRejectBlock)reject
{
    [self.core refresh:request resolve:resolve reject:^(NSString *code, NSString *message, NSString *nativeError) {
        RNAppAuthReject(reject, code, message, nativeError);
    }];
}

- (void)revoke:(NSDictionary *)request
       resolve:(RCTPromiseResolveBlock)resolve
        reject:(RCTPromiseRejectBlock)reject
{
    [self.core revoke:request resolve:resolve reject:^(NSString *code, NSString *message, NSString *nativeError) {
        RNAppAuthReject(reject, code, message, nativeError);
    }];
}

- (void)logout:(NSDictionary *)request
       resolve:(RCTPromiseResolveBlock)resolve
        reject:(RCTPromiseRejectBlock)reject
{
    [self.core logout:request resolve:resolve reject:^(NSString *code, NSString *message, NSString *nativeError) {
        RNAppAuthReject(reject, code, message, nativeError);
    }];
}

- (void)cancel:(RCTPromiseResolveBlock)resolve
        reject:(RCTPromiseRejectBlock)reject
{
    [self.core cancelWithResolve:resolve];
}

@end
