package com.rnappauth.browser

import com.rnappauth.core.AppAuthCore
import com.rnappauth.flow.Failure

/**
 * Which activity of the app would receive the redirect on the Custom Tabs path, decided before any
 * browser opens. 10.0 removes AppAuth's two activities; an app that re-declared AppAuth's
 * receiver (the 9.x pattern for several redirect schemes) still has it, and it forwards to an
 * activity that no longer exists, so the redirect would be lost.
 */
internal object RedirectReceivers {
  const val LEGACY_RECEIVER = "net.openid.appauth.RedirectUriReceiverActivity"
  const val RECEIVER = "com.rnappauth.RNAppAuthRedirectActivity"

  /**
   * [receivers]: the class names of the app's own activities that resolve a VIEW intent for
   * [redirectUri]. Returns the rejection, or null when the redirect reaches RNAppAuthRedirectActivity
   * and nothing else.
   */
  fun check(redirectUri: String, receivers: List<String>): Failure? =
    when {
      LEGACY_RECEIVER in receivers ->
        Failure(
          AppAuthCore.CONFIGURATION_ERROR,
          "The app's AndroidManifest.xml declares $LEGACY_RECEIVER for the redirect $redirectUri, which " +
            "react-native-app-auth 10 no longer uses. Declare $RECEIVER instead, with tools:node=\"replace\" " +
            "and the same intent filters.",
        )
      RECEIVER !in receivers ->
        Failure(
          AppAuthCore.CONFIGURATION_ERROR,
          "No activity of the app receives the redirect $redirectUri. Set manifestPlaceholders.appAuthRedirectScheme " +
            "to its scheme in android/app/build.gradle, or declare $RECEIVER with an intent filter for it.",
        )
      else -> null
    }
}
