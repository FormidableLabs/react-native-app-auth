import React
import React_RCTAppDelegate
import ReactAppDependencyProvider
import UIKit

class SceneDelegate: RCTDefaultReactNativeFactoryDelegate, UIWindowSceneDelegate {
  var window: UIWindow?
  var reactNativeFactory: RCTReactNativeFactory?

  func scene(
    _ scene: UIScene,
    willConnectTo session: UISceneSession,
    options connectionOptions: UIScene.ConnectionOptions
  ) {
    guard let windowScene = scene as? UIWindowScene else {
      return
    }

    dependencyProvider = RCTAppDependencyProvider()
    reactNativeFactory = RCTReactNativeFactory(delegate: self)
    window = UIWindow(windowScene: windowScene)

    #if DEBUG
      let devMenuConfiguration = RCTDevMenuConfiguration(
        devMenuEnabled: true,
        shakeGestureEnabled: true,
        keyboardShortcutsEnabled: true
      )
      reactNativeFactory?.devMenuConfiguration = devMenuConfiguration
    #endif

    // Cold-start links reach JavaScript through the connection options. Their URLs are not offered to
    // react-native-app-auth: this scene starts a new React Native instance, and the instance before it
    // (if any) dropped its sign-in when it went away, so the library would decline them. An app that
    // keeps one React Native instance across scene connections offers connectionOptions.urlContexts
    // to resumeExternalUserAgentFlow(with:) first, as scene(_:openURLContexts:) does below.
    reactNativeFactory?.startReactNative(
      withModuleName: "Example",
      in: window,
      connectionOptions: connectionOptions
    )
  }

  // Each URL goes to react-native-app-auth first. Linking gets the rest through its scene methods:
  // in a scene app, RCTLinkingManager's AppDelegate methods ignore the URL.
  func scene(_ scene: UIScene, openURLContexts URLContexts: Set<UIOpenURLContext>) {
    let appAuth = (UIApplication.shared.delegate as? AppDelegate)?.authorizationFlowManagerDelegate
    let remaining = URLContexts.filter { appAuth?.resumeExternalUserAgentFlow(with: $0.url) != true }
    if !remaining.isEmpty {
      RCTLinkingManager.scene(scene, openURLContexts: remaining)
    }
  }

  func scene(_ scene: UIScene, continue userActivity: NSUserActivity) {
    let appAuth = (UIApplication.shared.delegate as? AppDelegate)?.authorizationFlowManagerDelegate
    if userActivity.activityType == NSUserActivityTypeBrowsingWeb,
      appAuth?.resumeExternalUserAgentFlow(with: userActivity.webpageURL) == true
    {
      return
    }
    RCTLinkingManager.scene(scene, continue: userActivity)
  }

  override func bundleURL() -> URL? {
    #if DEBUG
      let provider = RCTBundleURLProvider.sharedSettings()
      // Prebuilt React Native fixes its default port at compile time. Honor the app build setting.
      if let port = Bundle.main.object(forInfoDictionaryKey: "ReactNativeDevServerPort") as? String,
        !port.isEmpty
      {
        provider.jsLocation = "localhost:\(port)"
      }
      return provider.jsBundleURL(forBundleRoot: "index")
    #else
      Bundle.main.url(forResource: "main", withExtension: "jsbundle")
    #endif
  }
}
