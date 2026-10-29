package com.rnappauth.browser

import android.app.ActivityManager
import android.app.ActivityManager.RunningAppProcessInfo

/**
 * Whether the app can open the browser now. Android 10 and later drop an activity start from the
 * background without telling the caller, so a launch from a timer or a push handler would leave the
 * flow waiting for a browser that never opened. A launch is allowed only while one of the app's
 * activities is on screen, on every API level, so the rule does not depend on the device.
 */
object Foreground {
  fun allowsLaunch(importance: Int): Boolean =
    importance == RunningAppProcessInfo.IMPORTANCE_FOREGROUND || importance == RunningAppProcessInfo.IMPORTANCE_VISIBLE

  fun allowsLaunch(): Boolean = allowsLaunch(RunningAppProcessInfo().also(ActivityManager::getMyMemoryState).importance)
}
