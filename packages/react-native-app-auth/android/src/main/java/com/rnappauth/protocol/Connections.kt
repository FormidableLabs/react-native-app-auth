package com.rnappauth.protocol

import android.net.Uri
import com.rnappauth.requests.CustomHeaders
import net.openid.appauth.connectivity.ConnectionBuilder
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** The endpoints a call talks to, each with its own `customHeaders` entry. */
internal enum class Endpoint {
  Authorize,
  Token,
  Register,
}

/**
 * How one call opens HTTP connections: its headers, its timeout (connect and read), and whether
 * plain `http://` is allowed. Built per call from that call's request and never shared (I6).
 */
internal data class ConnectionOptions(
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
        timeoutMillis = timeoutMillis.toInt().coerceAtLeast(1),
        allowInsecureHttp = allowInsecureHttp,
      )
    }
  }
}

/**
 * The connection builder AppAuth uses for every request of one call: https only, or http and https
 * with `dangerouslyAllowInsecureHttpRequests`. TLS is always verified, also in insecure mode.
 * Redirects are not followed, as in AppAuth's own builder.
 */
internal class HttpConnectionBuilder(
  val options: ConnectionOptions,
  /** Reads the reply of a token or registration request before AppAuth does; null for discovery. */
  private val replies: ReplyReader? = null,
) : ConnectionBuilder {
  override fun openConnection(uri: Uri): HttpURLConnection = open(uri.toString())

  @Throws(IOException::class)
  fun open(url: String): HttpURLConnection {
    val scheme = url.substringBefore(':', "").lowercase()
    // An IOException, because AppAuth's request tasks catch only IOException and JSONException:
    // anything else escapes the background task and crashes the app instead of failing the call.
    if (scheme == HTTP && !options.allowInsecureHttp) {
      throw IOException("Only https connections are permitted; set dangerouslyAllowInsecureHttpRequests to allow http")
    }
    if (scheme != HTTPS && scheme != HTTP) {
      throw IOException("Only http and https connections are permitted")
    }
    val connection = URL(url).openConnection() as HttpURLConnection
    connection.connectTimeout = options.timeoutMillis
    connection.readTimeout = options.timeoutMillis
    connection.instanceFollowRedirects = false
    for ((name, value) in options.headers) {
      // A control character in a name or value (on Android also non-ASCII) throws
      // IllegalArgumentException; turn it into an IOException for the reason above. The message
      // leaves out the platform's, which can quote the value.
      try {
        connection.setRequestProperty(name, value)
      } catch (error: IllegalArgumentException) {
        throw IOException("The connection refused the header \"$name\" or its value", error)
      }
    }
    return if (replies != null) ReplyConnection(connection, replies) else connection
  }

  private companion object {
    const val HTTP = "http"
    const val HTTPS = "https"
  }
}
