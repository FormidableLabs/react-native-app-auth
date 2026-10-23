package com.rnappauth

import android.content.Intent
import com.facebook.react.bridge.Promise
import com.facebook.react.bridge.ReactApplicationContext
import com.facebook.react.bridge.ReadableMap
import com.facebook.react.module.annotations.ReactModule
import com.rnappauth.requests.RequestParser

/**
 * The TurboModule for the spec in src/NativeRNAppAuth.ts. Each method parses its request with
 * [RequestParser] and calls [LegacyRNAppAuthModule], which keeps the 9.x implementation. React
 * Native calls these methods on its native modules thread, as it called the 9.x methods, and they
 * forward on that thread.
 */
@ReactModule(name = RNAppAuthModule.NAME)
class RNAppAuthModule(reactContext: ReactApplicationContext) : NativeRNAppAuthSpec(reactContext) {
  private val implementation = LegacyRNAppAuthModule(reactContext)

  override fun prefetchConfiguration(request: ReadableMap, promise: Promise) {
    val parsed = parse(promise) { RequestParser.parsePrefetchConfiguration(request) } ?: return
    implementation.prefetchConfiguration(
      parsed.warmAndPrefetchChrome,
      parsed.issuer,
      // redirectUrl, clientId and scopes: 9.x passed them, and the implementation never reads them.
      null,
      null,
      null,
      parsed.serviceConfiguration,
      parsed.dangerouslyAllowInsecureHttpRequests,
      parsed.customHeaders,
      parsed.connectionTimeoutMillis,
      promise,
    )
  }

  override fun registerClient(request: ReadableMap, promise: Promise) {
    val parsed = parse(promise) { RequestParser.parseRegister(request) } ?: return
    implementation.register(
      parsed.issuer,
      parsed.redirectUrls,
      parsed.responseTypes,
      parsed.grantTypes,
      parsed.subjectType,
      parsed.tokenEndpointAuthMethod,
      parsed.additionalParameters,
      parsed.serviceConfiguration,
      parsed.connectionTimeoutMillis,
      parsed.dangerouslyAllowInsecureHttpRequests,
      parsed.customHeaders,
      promise,
    )
  }

  override fun authorize(request: ReadableMap, promise: Promise) {
    val parsed = parse(promise) { RequestParser.parseAuthorize(request) } ?: return
    // androidUseAuthTab is parsed and not used yet: the browser still opens through AppAuth.
    implementation.authorize(
      parsed.issuer,
      parsed.redirectUrl,
      parsed.clientId,
      parsed.clientSecret,
      parsed.scopes,
      parsed.additionalParameters,
      parsed.serviceConfiguration,
      parsed.skipCodeExchange,
      parsed.connectionTimeoutMillis,
      parsed.useNonce,
      parsed.usePKCE,
      parsed.clientAuthMethod,
      parsed.dangerouslyAllowInsecureHttpRequests,
      parsed.customHeaders,
      parsed.androidAllowCustomBrowsers,
      parsed.androidTrustedWebActivity,
      parsed.androidPrefersEphemeralSession,
      promise,
    )
  }

  override fun resumePendingAuthorize(request: ReadableMap, promise: Promise) {
    val parsed = parse(promise) { RequestParser.parseResumePendingAuthorize(request) } ?: return
    implementation.resumePendingAuthorize(
      parsed.additionalParameters,
      parsed.connectionTimeoutMillis,
      parsed.customHeaders,
      parsed.dangerouslyAllowInsecureHttpRequests,
      parsed.clientSecret,
      parsed.clientAuthMethod,
      parsed.skipCodeExchange,
      promise,
    )
  }

  override fun refresh(request: ReadableMap, promise: Promise) {
    val parsed = parse(promise) { RequestParser.parseRefresh(request) } ?: return
    implementation.refresh(
      parsed.issuer,
      parsed.redirectUrl,
      parsed.clientId,
      parsed.clientSecret,
      parsed.refreshToken,
      parsed.scopes,
      parsed.additionalParameters,
      parsed.serviceConfiguration,
      parsed.connectionTimeoutMillis,
      parsed.clientAuthMethod,
      parsed.dangerouslyAllowInsecureHttpRequests,
      parsed.customHeaders,
      parsed.androidAllowCustomBrowsers,
      promise,
    )
  }

  override fun logout(request: ReadableMap, promise: Promise) {
    val parsed = parse(promise) { RequestParser.parseLogout(request) } ?: return
    implementation.logout(
      parsed.issuer,
      parsed.idToken,
      parsed.postLogoutRedirectUrl,
      parsed.serviceConfiguration,
      parsed.additionalParameters,
      parsed.dangerouslyAllowInsecureHttpRequests,
      parsed.androidAllowCustomBrowsers,
      promise,
    )
  }

  override fun cancel(promise: Promise) {
    // The Android implementation cannot cancel a flow in flight yet, so nothing is cancelled.
    promise.resolve(false)
  }

  override fun invalidate() {
    implementation.invalidate()
    super.invalidate()
  }

  private inline fun <T> parse(promise: Promise, parse: () -> T): T? =
    try {
      parse()
    } catch (error: IllegalArgumentException) {
      promise.reject("configuration_error", error.message, error)
      null
    }

  companion object {
    const val NAME = NativeRNAppAuthSpec.NAME

    // Apps' MainActivity code from 9.x forwards activity results through this class; the members
    // below keep that code compiling and working unchanged.

    const val AUTHORIZATION_REQUEST_CODE = LegacyRNAppAuthModule.AUTHORIZATION_REQUEST_CODE

    const val CUSTOM_TAB_PACKAGE_NAME = LegacyRNAppAuthModule.CUSTOM_TAB_PACKAGE_NAME

    @JvmStatic
    fun stashAuthorizationResult(data: Intent?) {
      LegacyRNAppAuthModule.stashAuthorizationResult(data)
    }
  }
}
