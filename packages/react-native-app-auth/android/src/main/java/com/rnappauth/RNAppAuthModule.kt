package com.rnappauth

import android.content.Intent
import com.facebook.react.bridge.Arguments
import com.facebook.react.bridge.Promise
import com.facebook.react.bridge.ReactApplicationContext
import com.facebook.react.bridge.ReadableMap
import com.facebook.react.module.annotations.ReactModule
import com.rnappauth.browser.BrowserPath
import com.rnappauth.browser.BrowserResultSink
import com.rnappauth.core.AppAuthCore
import com.rnappauth.core.Reply
import com.rnappauth.flow.Delivery
import com.rnappauth.flow.LaunchFailure
import com.rnappauth.flow.Settlement
import com.rnappauth.requests.RequestParser

/**
 * The TurboModule for the spec in src/NativeRNAppAuth.ts. Each method parses its request with
 * [RequestParser] and hands it to [AppAuthCore] with a [Reply] that settles the promise; the result
 * maps become React Native maps here and nowhere else.
 *
 * Threads: React Native calls the spec methods on its native modules thread. Browser events arrive
 * on the main thread. AppAuth calls back on the main thread. Promises are settled on the thread of
 * the event that ends the call; the core's coordinator is safe to use from all of them.
 *
 * Browser results reach the module through [BrowserResultSink], where RNAppAuthActivity reports;
 * the module listens from creation until [invalidate]. Results that arrive when no module exists
 * (the process died, or JS reloaded, while the browser was open) wait in the sink's process-wide
 * stash for `resumePendingAuthorize()`. No host activity code is needed.
 */
@ReactModule(name = RNAppAuthModule.NAME)
public class RNAppAuthModule(reactContext: ReactApplicationContext) : NativeRNAppAuthSpec(reactContext) {
  private val sink = BrowserResultSink.process
  private val core = AppAuthCore(AndroidPlatform(reactContext) { reactContext.currentActivity }, sink.stash)

  private val browserEvents =
    object : BrowserResultSink.Listener {
      override fun shouldOpen(state: String) = core.shouldOpenBrowser(state)

      override fun awaitedRedirectState() = core.awaitedRedirectState()

      override fun presented(state: String, path: BrowserPath) = core.onBrowserPresented(state)

      override fun presentFailed(state: String, failure: LaunchFailure) = core.onBrowserLaunchFailed(state, failure)

      override fun accept(delivery: Delivery) = core.acceptBrowserResult(delivery)
    }

  init {
    sink.listen(browserEvents)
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

  override fun revoke(request: ReadableMap, promise: Promise) {
    val parsed = parse(promise) { RequestParser.parseRevoke(request) } ?: return
    core.revoke(parsed, promise.reply())
  }

  override fun logout(request: ReadableMap, promise: Promise) {
    val parsed = parse(promise) { RequestParser.parseLogout(request) } ?: return
    core.logout(parsed, promise.reply())
  }

  override fun cancel(promise: Promise) {
    core.cancel(promise.reply())
  }

  override fun invalidate() {
    sink.stopListening(browserEvents)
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

  public companion object {
    public const val NAME: String = NativeRNAppAuthSpec.NAME

    // Apps' MainActivity code from 9.x forwards activity results through this class. Nothing
    // arrives that way any more; the members below keep that code compiling.

    @Deprecated("10.0 needs no MainActivity code; nothing is started for a result with this code.")
    public const val AUTHORIZATION_REQUEST_CODE: Int = 52

    @Deprecated("10.0 selects the browser with androidAllowCustomBrowsers.")
    public const val CUSTOM_TAB_PACKAGE_NAME: String = "com.android.chrome"

    /**
     * Does nothing. 9.x needed the host's MainActivity to forward authorization results here; 10.0
     * receives them in its own activity, so the call can be removed. It never clears the stash.
     */
    @Deprecated("10.0 needs no MainActivity code; remove the onActivityResult override that calls this.")
    @JvmStatic
    @Suppress("UNUSED_PARAMETER")
    public fun stashAuthorizationResult(data: Intent?): Unit = Unit
  }
}
