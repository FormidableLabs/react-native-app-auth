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

    // Cold-start links reach JavaScript through the connection options.
    reactNativeFactory?.startReactNative(
      withModuleName: "Example",
      in: window,
      connectionOptions: connectionOptions
    )
  }

  // The AppDelegate offers each URL to react-native-app-auth first, then to Linking.
  func scene(_ scene: UIScene, openURLContexts URLContexts: Set<UIOpenURLContext>) {
    guard let appDelegate = UIApplication.shared.delegate as? AppDelegate else { return }
    for context in URLContexts {
      _ = appDelegate.application(UIApplication.shared, open: context.url, options: [:])
    }
  }

  func scene(_ scene: UIScene, continue userActivity: NSUserActivity) {
    guard let appDelegate = UIApplication.shared.delegate as? AppDelegate else { return }
    _ = appDelegate.application(UIApplication.shared, continue: userActivity, restorationHandler: { _ in })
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
