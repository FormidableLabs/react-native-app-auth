package com.rnappauth.protocol

import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.security.Permission

/**
 * The token reply rule both platforms follow (test-fixtures/token-replies.json). AppAuth-Android
 * fails a reply without `token_type` and crashes on an empty one, and fails an `expires_in` it cannot
 * read as a number. So the token endpoint's reply is rewritten before AppAuth parses it: a
 * `token_type` that is absent, null or empty becomes "Bearer" (RFC 6750), and an `expires_in` that is
 * no number or numeric string is removed. AppAuth throws on an empty token field, outside the call's
 * callback, and reads JSON null as the string "null", so a bad `access_token`, `refresh_token`,
 * `id_token` or non-string `token_type` throws [MalformedReply] here instead, which AppAuth hands to the callback. A null or
 * empty `refresh_token` counts as absent. A reply with `error`, or one that is no JSON object, stays
 * as it is.
 */
internal object TokenReplies : ReplyReader {
  const val DEFAULT_TOKEN_TYPE = "Bearer"
  private const val TOKEN_TYPE = "token_type"
  private const val EXPIRES_IN = "expires_in"
  private const val ACCESS_TOKEN = "access_token"
  private const val REFRESH_TOKEN = "refresh_token"
  private const val ID_TOKEN = "id_token"
  private const val ERROR = "error"
  private const val RESPONSE = "token"

  override fun read(body: String): String {
    val json =
      try {
        JSONObject(body)
      } catch (_: JSONException) {
        return body
      }
    if (json.has(ERROR)) return body
    if (!json.isNonEmptyString(ACCESS_TOKEN)) throw MalformedReply(RESPONSE, ACCESS_TOKEN)
    var changed = false
    when (val refresh = json.opt(REFRESH_TOKEN)) {
      null -> Unit
      JSONObject.NULL, "" -> {
        json.remove(REFRESH_TOKEN)
        changed = true
      }
      !is String -> throw MalformedReply(RESPONSE, REFRESH_TOKEN)
    }
    if (json.has(ID_TOKEN) && !json.isNonEmptyString(ID_TOKEN)) throw MalformedReply(RESPONSE, ID_TOKEN)
    val tokenType = json.opt(TOKEN_TYPE)
    if (tokenType == null || tokenType == JSONObject.NULL || tokenType == "") {
      json.put(TOKEN_TYPE, DEFAULT_TOKEN_TYPE)
      changed = true
    } else if (tokenType !is String) {
      throw MalformedReply(RESPONSE, TOKEN_TYPE)
    }
    if (json.has(EXPIRES_IN) && !readsAsSeconds(json.opt(EXPIRES_IN))) {
      json.remove(EXPIRES_IN)
      changed = true
    }
    return if (changed) json.toString() else body
  }

  private fun JSONObject.isNonEmptyString(key: String): Boolean = (opt(key) as? String)?.isNotEmpty() == true

  // Kotlin's toDouble also takes "3600d" and Swift's Double takes "0x10"; both platforms take only this.
  private val DECIMAL = Regex("[+-]?(\\d+\\.?\\d*|\\.\\d+)([eE][+-]?\\d+)?")

  private fun readsAsSeconds(value: Any?): Boolean =
    when (value) {
      is Boolean -> false
      is Number -> true
      is String -> DECIMAL.matches(value.trim()) && value.trim().toDouble().isFinite()
      else -> false
    }
}

/** Reads a reply body before AppAuth parses it: returns the body AppAuth reads, or throws [RejectedReply]. */
internal fun interface ReplyReader {
  fun read(body: String): String
}

/**
 * The registration reply rule (test-fixtures/registration-replies.json), checked before AppAuth
 * parses the reply. AppAuth's registration task throws on an empty `client_id` outside its callback,
 * and when a required pair is incomplete it returns without calling back, so the call never settled:
 * `client_id` must be a non-empty string, `client_secret` needs `client_secret_expires_at`, and
 * `registration_access_token` and `registration_client_uri` come together.
 */
internal object RegistrationReplies : ReplyReader {
  private const val RESPONSE = "registration"
  private const val CLIENT_ID = "client_id"
  private const val CLIENT_SECRET = "client_secret"
  private const val CLIENT_SECRET_EXPIRES_AT = "client_secret_expires_at"
  private const val REGISTRATION_ACCESS_TOKEN = "registration_access_token"
  private const val REGISTRATION_CLIENT_URI = "registration_client_uri"
  private const val ERROR = "error"

  override fun read(body: String): String {
    val json =
      try {
        JSONObject(body)
      } catch (_: JSONException) {
        return body
      }
    if (json.has(ERROR)) return body
    if ((json.opt(CLIENT_ID) as? String).isNullOrEmpty()) throw MalformedReply(RESPONSE, CLIENT_ID)
    if (json.has(CLIENT_SECRET) && !json.has(CLIENT_SECRET_EXPIRES_AT)) throw MalformedReply(RESPONSE, CLIENT_SECRET_EXPIRES_AT)
    if (json.has(REGISTRATION_ACCESS_TOKEN) && !json.has(REGISTRATION_CLIENT_URI)) throw MalformedReply(RESPONSE, REGISTRATION_CLIENT_URI)
    if (json.has(REGISTRATION_CLIENT_URI) && !json.has(REGISTRATION_ACCESS_TOKEN)) throw MalformedReply(RESPONSE, REGISTRATION_ACCESS_TOKEN)
    return body
  }
}

/**
 * A reply the library rejects before AppAuth parses it. AppAuth's request tasks hand an IOException
 * from the connection to the call's callback; the message holds nothing of the reply.
 */
internal sealed class RejectedReply(message: String, val nativeError: String? = null) : IOException(message)

/** A reply whose [field] breaks the rule. */
internal class MalformedReply(response: String, val field: String) : RejectedReply("The $response response has no valid $field")

/** An error status whose reply is not an OAuth error response (RFC 6749 §5.2), as iOS reads it: a 4xx JSON object with a string `error`. */
internal class ErrorStatusReply(val status: Int) : RejectedReply("HTTP status $status", "HTTP status $status")

private fun isOAuthErrorReply(status: Int, body: String?): Boolean {
  if (status !in 400..499 || body == null) return false
  val error =
    try {
      JSONObject(body).opt("error")
    } catch (_: JSONException) {
      return false
    }
  return error is String && error.isNotEmpty()
}

/**
 * The connection of a token or registration request, as AppAuth's request uses it: every call goes
 * to [inner], and the reply body AppAuth reads is the one [reader] returned.
 */
internal class ReplyConnection(private val inner: HttpURLConnection, private val reader: ReplyReader) : HttpURLConnection(inner.url) {
  override fun getInputStream(): InputStream {
    val body = inner.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
    return ByteArrayInputStream(reader.read(body).toByteArray(Charsets.UTF_8))
  }

  override fun connect() = inner.connect()

  override fun disconnect() = inner.disconnect()

  override fun usingProxy(): Boolean = inner.usingProxy()

  override fun getOutputStream(): OutputStream = inner.outputStream

  // AppAuth's token request reads the body of every error status and parses one without `error`
  // as a token response, where an empty token field throws outside the callback.
  override fun getErrorStream(): InputStream? {
    val status = inner.responseCode
    val body = inner.errorStream?.use { it.readBytes().toString(Charsets.UTF_8) }
    if (!isOAuthErrorReply(status, body)) throw ErrorStatusReply(status)
    return ByteArrayInputStream(body!!.toByteArray(Charsets.UTF_8))
  }

  override fun getResponseCode(): Int = inner.responseCode

  override fun getResponseMessage(): String? = inner.responseMessage

  override fun setRequestMethod(method: String) {
    inner.requestMethod = method
  }

  override fun getRequestMethod(): String = inner.requestMethod

  override fun setRequestProperty(key: String, value: String?) = inner.setRequestProperty(key, value)

  override fun addRequestProperty(key: String, value: String?) = inner.addRequestProperty(key, value)

  override fun getRequestProperty(key: String): String? = inner.getRequestProperty(key)

  override fun getRequestProperties(): Map<String, List<String>> = inner.requestProperties

  override fun setDoOutput(doOutput: Boolean) {
    inner.doOutput = doOutput
  }

  override fun getDoOutput(): Boolean = inner.doOutput

  override fun setDoInput(doInput: Boolean) {
    inner.doInput = doInput
  }

  override fun getDoInput(): Boolean = inner.doInput

  override fun setUseCaches(useCaches: Boolean) {
    inner.useCaches = useCaches
  }

  override fun getUseCaches(): Boolean = inner.useCaches

  override fun setAllowUserInteraction(allow: Boolean) {
    inner.allowUserInteraction = allow
  }

  override fun getAllowUserInteraction(): Boolean = inner.allowUserInteraction

  override fun setIfModifiedSince(value: Long) {
    inner.ifModifiedSince = value
  }

  override fun getIfModifiedSince(): Long = inner.ifModifiedSince

  override fun setDefaultUseCaches(value: Boolean) {
    inner.defaultUseCaches = value
  }

  override fun getDefaultUseCaches(): Boolean = inner.defaultUseCaches

  override fun setConnectTimeout(timeout: Int) {
    inner.connectTimeout = timeout
  }

  override fun getConnectTimeout(): Int = inner.connectTimeout

  override fun setReadTimeout(timeout: Int) {
    inner.readTimeout = timeout
  }

  override fun getReadTimeout(): Int = inner.readTimeout

  override fun setInstanceFollowRedirects(followRedirects: Boolean) {
    inner.instanceFollowRedirects = followRedirects
  }

  override fun getInstanceFollowRedirects(): Boolean = inner.instanceFollowRedirects

  override fun setFixedLengthStreamingMode(contentLength: Int) = inner.setFixedLengthStreamingMode(contentLength)

  override fun setFixedLengthStreamingMode(contentLength: Long) = inner.setFixedLengthStreamingMode(contentLength)

  override fun setChunkedStreamingMode(chunkLength: Int) = inner.setChunkedStreamingMode(chunkLength)

  // The body changes length, so the reply's length header no longer describes it.
  override fun getContentLength(): Int = -1

  override fun getContentLengthLong(): Long = -1

  override fun getContentType(): String? = inner.contentType

  override fun getContentEncoding(): String? = inner.contentEncoding

  override fun getExpiration(): Long = inner.expiration

  override fun getDate(): Long = inner.date

  override fun getLastModified(): Long = inner.lastModified

  override fun getHeaderField(name: String?): String? = inner.getHeaderField(name)

  override fun getHeaderField(n: Int): String? = inner.getHeaderField(n)

  override fun getHeaderFieldKey(n: Int): String? = inner.getHeaderFieldKey(n)

  override fun getHeaderFields(): Map<String?, List<String>> = inner.headerFields

  override fun getHeaderFieldInt(name: String?, default: Int): Int = inner.getHeaderFieldInt(name, default)

  override fun getHeaderFieldLong(name: String?, default: Long): Long = inner.getHeaderFieldLong(name, default)

  override fun getHeaderFieldDate(name: String?, default: Long): Long = inner.getHeaderFieldDate(name, default)

  override fun getPermission(): Permission? = inner.permission

  override fun toString(): String = inner.toString()
}
