package com.rnappauth

import android.app.Activity
import android.content.Intent
import com.facebook.react.bridge.ActivityEventListener
import com.facebook.react.bridge.Arguments
import com.facebook.react.bridge.Promise
import com.facebook.react.bridge.ReactApplicationContext
import com.facebook.react.bridge.ReadableMap
import com.facebook.react.module.annotations.ReactModule
import com.rnappauth.browser.BrowserLauncher
import com.rnappauth.browser.BrowserResults
import com.rnappauth.core.AppAuthCore
import com.rnappauth.core.Reply
import com.rnappauth.flow.Delivery
import com.rnappauth.flow.Settlement
import com.rnappauth.recovery.RecoveryStash
import com.rnappauth.requests.RequestParser

/**
 * The TurboModule for the spec in src/NativeRNAppAuth.ts. Each method parses its request with
 * [RequestParser] and hands it to [AppAuthCore] with a [Reply] that settles the promise; the result
 * maps become React Native maps here and nowhere else.
 *
 * Threads: React Native calls the spec methods on its native modules thread. Activity results
 * arrive on the main thread. AppAuth calls back on the main thread. Promises are settled on the
 * thread of the event that ends the call; the core's coordinator is safe to use from all of them.
 *
 * Browser results reach the module through its activity event listener, which it removes in
 * [invalidate]. Results that arrive when the module does not exist (the process died while the
 * browser was open) reach the process-wide stash through the host's MainActivity patch and
 * [stashAuthorizationResult], which needs no module instance.
 */
@ReactModule(name = RNAppAuthModule.NAME)
class RNAppAuthModule(reactContext: ReactApplicationContext) : NativeRNAppAuthSpec(reactContext) {
  private val core = AppAuthCore(AndroidPlatform(reactContext) { reactContext.currentActivity }, resultStash)

  private val activityListener =
    object : ActivityEventListener {
      override fun onActivityResult(activity: Activity, requestCode: Int, resultCode: Int, data: Intent?) {
        when (requestCode) {
          AUTHORIZATION_REQUEST_CODE -> core.onBrowserResult(BrowserResults.authorization(data))
          END_SESSION_REQUEST_CODE -> core.onBrowserResult(BrowserResults.endSession(data))
        }
      }

      override fun onNewIntent(intent: Intent) = Unit
    }

  init {
    reactContext.addActivityEventListener(activityListener)
  }

  override fun prefetchConfiguration(request: ReadableMap, promise: Promise) {
    val parsed = parse(promise) { RequestParser.parsePrefetchConfiguration(request) } ?: return
    core.prefetchConfiguration(parsed, promise.reply())
  }

  override fun registerClient(request: ReadableMap, promise: Promise) {
    val parsed = parse(promise) { RequestParser.parseRegister(request) } ?: return
    core.register(parsed, promise.reply())
  }

  override fun authorize(request: ReadableMap, promise: Promise) {
    // androidUseAuthTab is parsed and not used yet: the browser still opens through AppAuth.
    val parsed = parse(promise) { RequestParser.parseAuthorize(request) } ?: return
    core.authorize(parsed, promise.reply())
  }

  override fun resumePendingAuthorize(request: ReadableMap, promise: Promise) {
    val parsed = parse(promise) { RequestParser.parseResumePendingAuthorize(request) } ?: return
    core.resumePendingAuthorize(parsed, promise.reply())
  }

  override fun refresh(request: ReadableMap, promise: Promise) {
    val parsed = parse(promise) { RequestParser.parseRefresh(request) } ?: return
    core.refresh(parsed, promise.reply())
  }

  override fun logout(request: ReadableMap, promise: Promise) {
    val parsed = parse(promise) { RequestParser.parseLogout(request) } ?: return
    core.logout(parsed, promise.reply())
  }

  override fun cancel(promise: Promise) {
    core.cancel(promise.reply())
  }

  override fun invalidate() {
    reactApplicationContext.removeActivityEventListener(activityListener)
    core.invalidate()
    super.invalidate()
  }

  private inline fun <T> parse(promise: Promise, parse: () -> T): T? =
    try {
      parse()
    } catch (error: IllegalArgumentException) {
      promise.reject(AppAuthCore.CONFIGURATION_ERROR, error.message, error)
      null
    }

  private fun Promise.reply(): Reply =
    Reply { settlement ->
      when (settlement) {
        is Settlement.Success -> resolve(toReactNative(settlement.value))
        is Settlement.Rejected -> {
          val failure = settlement.failure
          val userInfo = failure.nativeError?.let { Arguments.createMap().apply { putString("nativeError", it) } }
          reject(failure.code, failure.message, failure.cause, userInfo)
        }
      }
    }

  @Suppress("UNCHECKED_CAST")
  private fun toReactNative(value: Any?): Any? =
    when (value) {
      is Map<*, *> -> Arguments.makeNativeMap(value as Map<String, Any?>)
      else -> value
    }

  companion object {
    const val NAME = NativeRNAppAuthSpec.NAME

    // Apps' MainActivity code from 9.x forwards activity results through this class; the members
    // below keep that code compiling and working unchanged.

    const val AUTHORIZATION_REQUEST_CODE = BrowserLauncher.AUTHORIZATION_REQUEST_CODE

    const val CUSTOM_TAB_PACKAGE_NAME = "com.android.chrome"

    internal const val END_SESSION_REQUEST_CODE = BrowserLauncher.END_SESSION_REQUEST_CODE

    /** The process-wide stash for authorize results that arrive with no live flow (I2, I7). */
    internal val resultStash = RecoveryStash<Delivery> { it.token }

    /**
     * Offers an authorization result to the stash, for `resumePendingAuthorize()`. Called by the
     * host's MainActivity patch before React Native dispatches the result to the module; a result
     * the module then takes, or one already consumed, is never claimed. `null` clears the stash.
     */
    @JvmStatic
    fun stashAuthorizationResult(data: Intent?) {
      if (data == null) {
        resultStash.clear()
      } else {
        resultStash.offer(BrowserResults.authorization(data))
      }
    }
  }
}
