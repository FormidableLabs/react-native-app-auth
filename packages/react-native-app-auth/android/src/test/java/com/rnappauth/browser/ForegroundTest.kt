package com.rnappauth.browser

import android.app.ActivityManager.RunningAppProcessInfo
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ForegroundTest {
  @Test
  fun aVisibleAppMayOpenTheBrowser() {
    assertTrue(Foreground.allowsLaunch(RunningAppProcessInfo.IMPORTANCE_FOREGROUND))
    assertTrue(Foreground.allowsLaunch(RunningAppProcessInfo.IMPORTANCE_VISIBLE))
  }

  // A foreground service does not let an app start activities from the background.
  @Test
  fun aBackgroundAppMayNot() {
    for (importance in listOf(
      RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE,
      RunningAppProcessInfo.IMPORTANCE_PERCEPTIBLE,
      RunningAppProcessInfo.IMPORTANCE_SERVICE,
      RunningAppProcessInfo.IMPORTANCE_CACHED,
      RunningAppProcessInfo.IMPORTANCE_GONE,
    )) {
      assertFalse("importance $importance", Foreground.allowsLaunch(importance))
    }
  }
}
