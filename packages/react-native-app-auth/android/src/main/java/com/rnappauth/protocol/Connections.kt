package com.rnappauth.protocol

import android.annotation.SuppressLint
import android.net.Uri
import com.rnappauth.requests.CustomHeaders
import net.openid.appauth.connectivity.ConnectionBuilder
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.SecureRandom
import java.security.cert.X509Certificate
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager

/** The endpoints a call talks to, each with its own `customHeaders` entry. */
enum class Endpoint {
  Authorize,
  Token,
  Register,
}

/**
 * How one call opens HTTP connections: its headers, its timeout (connect and read), and whether
 * plain `http://` is allowed. Built per call from that call's request and never shared (I6).
 */
data class ConnectionOptions(
  val headers: Map<String, String>,
  val timeoutMillis: Int,
  val allowInsecureHttp: Boolean,
) {
  companion object {
    /** The Android default when a request has no `connectionTimeoutSeconds` (15 s, as in 9.x). */
    const val DEFAULT_TIMEOUT_MILLIS = 15_000.0

    /**
     * `additionalHeaders` go on every request of the call, then the endpoint's `customHeaders`
     * entry, which wins for a header named in both.
     */
    fun of(
      endpoint: Endpoint?,
      customHeaders: CustomHeaders?,
      additionalHeaders: Map<String, String>?,
      timeoutMillis: Double,
      allowInsecureHttp: Boolean,
    ): ConnectionOptions {
      val perEndpoint =
        when (endpoint) {
          Endpoint.Authorize -> customHeaders?.authorize
          Endpoint.Token -> customHeaders?.token
          Endpoint.Register -> customHeaders?.register
          null -> null
        }
      return ConnectionOptions(
        headers = additionalHeaders.orEmpty() + perEndpoint.orEmpty(),
        timeoutMillis = timeoutMillis.toInt(),
        allowInsecureHttp = allowInsecureHttp,
      )
    }
  }
}

/**
 * The connection builder AppAuth uses for every request of one call: https only, or, with
 * `dangerouslyAllowInsecureHttpRequests`, http and https with any certificate and host name, as
 * 9.x did. Redirects are not followed, as in AppAuth's own builder.
 */
class HttpConnectionBuilder(val options: ConnectionOptions) : ConnectionBuilder {
  override fun openConnection(uri: Uri): HttpURLConnection = open(uri.toString())

  @Throws(IOException::class)
  fun open(url: String): HttpURLConnection {
    val scheme = url.substringBefore(':', "").lowercase()
    require(scheme == HTTPS || (scheme == HTTP && options.allowInsecureHttp)) {
      if (scheme == HTTP) {
        "Only https connections are permitted; set dangerouslyAllowInsecureHttpRequests to allow http"
      } else {
        "Only http and https connections are permitted"
      }
    }
    val connection = URL(url).openConnection() as HttpURLConnection
    connection.connectTimeout = options.timeoutMillis
    connection.readTimeout = options.timeoutMillis
    connection.instanceFollowRedirects = false
    if (options.allowInsecureHttp && connection is HttpsURLConnection) {
      connection.sslSocketFactory = TRUSTING_CONTEXT.socketFactory
      connection.hostnameVerifier = HostnameVerifier { _, _ -> true }
    }
    for ((name, value) in options.headers) {
      connection.setRequestProperty(name, value)
    }
    return connection
  }

  private companion object {
    const val HTTP = "http"
    const val HTTPS = "https"

    val TRUSTING_CONTEXT: SSLContext by lazy {
      @SuppressLint("TrustAllX509TrustManager", "CustomX509TrustManager")
      val trustAll =
        object : X509TrustManager {
          override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()

          override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = Unit

          override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) = Unit
        }
      SSLContext.getInstance("TLS").apply { init(null, arrayOf(trustAll), SecureRandom()) }
    }
  }
}
