// Swift Package Manager only (see RNAppAuthSwiftBridge.h). An Objective-C file can import the Swift
// module; RNAppAuth.mm, as Objective-C++, cannot.
#import "RNAppAuthSwiftBridge.h"
@import RNAppAuthSwift;

// Declares the conformance here, so the compiler checks the protocol against the Swift class.
@interface RNAppAuthCoreBridge (RNAppAuthCoreBridging) <RNAppAuthCoreBridging>
@end

@implementation RNAppAuthCoreBridge (RNAppAuthCoreBridging)
@end

id<RNAppAuthCoreBridging> RNAppAuthMakeCoreBridge(UIViewController *_Nullable (^presenter)(void),
                                                  BOOL (^redirectForwarding)(void)) {
    return [[RNAppAuthCoreBridge alloc] initWithPresenter:presenter redirectForwarding:redirectForwarding];
}
