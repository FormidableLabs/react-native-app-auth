import React
import UIKit

// The window, React Native and every URL live in SceneDelegate: in a scene app, UIKit does not call
// the AppDelegate's open-URL or user-activity methods.
@main
class AppDelegate: UIResponder, UIApplicationDelegate,
  RNAppAuthAuthorizationFlowManager
{
  // Required by RNAppAuthAuthorizationFlowManager protocol. react-native-app-auth sets it for an
  // iosCustomBrowser launch, and SceneDelegate offers each URL to it.
  public weak var authorizationFlowManagerDelegate:
    RNAppAuthAuthorizationFlowManagerDelegate?

  func application(
    _ application: UIApplication,
    didFinishLaunchingWithOptions launchOptions: [UIApplication
      .LaunchOptionsKey: Any]? = nil
  ) -> Bool {
    true
  }
}
