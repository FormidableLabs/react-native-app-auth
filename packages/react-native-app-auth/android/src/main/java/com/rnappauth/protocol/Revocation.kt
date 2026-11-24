package com.rnappauth.protocol

import com.rnappauth.flow.Failure
import com.rnappauth.flow.Settlement
import com.rnappauth.requests.RevokeRequest
import java.io.IOException
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/**
 * The RFC 7009 revocation request, on the connection [HttpConnectionBuilder] opens for the call: no
 * redirect is followed, plain `http://` needs the call's flag, and the timeout is the call's. Plain
 * Kotlin and java.net, so JVM tests run it on the wire. Blocking: call it off the main thread.
 */
internal object Revocation {
  const val REVOKE_FAILED = "revoke_failed"
  const val REQUEST_FAILED = "Token revocation request failed"

  fun post(endpoint: String, request: RevokeRequest, builder: HttpConnectionBuilder): Settlement =
    try {
      val connection = builder.open(endpoint)
      try {
        connection.requestMethod = "POST"
        connection.doOutput = true
        connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
        val secret = request.clientSecret
        if (request.includeBasicAuth && secret != null) {
          connection.setRequestProperty("Authorization", basicAuthorization(request.clientId, secret))
        }
        val body = body(request).toByteArray(StandardCharsets.UTF_8)
        connection.setFixedLengthStreamingMode(body.size)
        connection.outputStream.use { it.write(body) }
        val status = connection.responseCode
        if (status in 200..299) {
          Settlement.Success(null)
        } else {
          Settlement.Rejected(Failure(REVOKE_FAILED, "Token revocation failed with HTTP status $status"))
        }
      } finally {
        connection.disconnect()
      }
    } catch (error: IOException) {
      Settlement.Rejected(Failure(REVOKE_FAILED, REQUEST_FAILED, nativeError = error.message ?: error.toString()))
    }

  /** `token`, then `client_id` when asked: RFC 7009 does not need it, some servers do. */
  fun body(request: RevokeRequest): String {
    val token = "token=${formEncode(request.tokenToRevoke)}"
    return if (request.sendClientId) "$token&client_id=${formEncode(request.clientId)}" else token
  }

  /**
   * RFC 6749 section 2.3.1, as AppAuth's ClientSecretBasic builds the token endpoint's header, so one
   * client presents the same credentials to both endpoints.
   */
  fun basicAuthorization(clientId: String, clientSecret: String): String =
    "Basic " + base64("${formEncode(clientId)}:${formEncode(clientSecret)}".toByteArray(StandardCharsets.UTF_8))

  /** application/x-www-form-urlencoded: all but A-Z a-z 0-9 * - . _ from UTF-8; a space is `+`. */
  private fun formEncode(value: String): String = URLEncoder.encode(value, "UTF-8")

  // java.util.Base64 needs API 26, and android.util.Base64 does not run in JVM tests.
  private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

  /** Standard base64 with padding. */
  fun base64(bytes: ByteArray): String {
    val out = StringBuilder((bytes.size + 2) / 3 * 4)
    var index = 0
    while (index < bytes.size) {
      val remaining = bytes.size - index
      val b0 = bytes[index].toInt() and 0xff
      val b1 = if (remaining > 1) bytes[index + 1].toInt() and 0xff else 0
      val b2 = if (remaining > 2) bytes[index + 2].toInt() and 0xff else 0
      out.append(ALPHABET[b0 shr 2])
      out.append(ALPHABET[(b0 and 0x03) shl 4 or (b1 shr 4)])
      out.append(if (remaining > 1) ALPHABET[(b1 and 0x0f) shl 2 or (b2 shr 6)] else '=')
      out.append(if (remaining > 2) ALPHABET[b2 and 0x3f] else '=')
      index += 3
    }
    return out.toString()
  }
}
