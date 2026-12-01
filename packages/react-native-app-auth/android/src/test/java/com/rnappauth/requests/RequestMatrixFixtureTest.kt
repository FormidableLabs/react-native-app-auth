package com.rnappauth.requests

import com.facebook.react.bridge.JavaOnlyArray
import com.facebook.react.bridge.JavaOnlyMap
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.File
import java.lang.reflect.Modifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/**
 * Parses every request in test-fixtures/request-matrix.json, the requests the JS adapter is pinned
 * to send, and checks each parsed value against the fixture: sent values arrive unchanged (maps and
 * arrays as plain Kotlin maps and lists), absent or null values take the contract default (the
 * timeout included). Every key the fixture sends must be read on Android unless only iOS uses it.
 */
@RunWith(Parameterized::class)
class RequestMatrixFixtureTest(
  private val id: String,
  private val nativeMethod: String,
  private val request: JsonObject,
) {
  companion object {
    private val IOS_ONLY_KEYS = setOf("iosCustomBrowser", "iosPrefersEphemeralSession")
    private val FLAGS_DEFAULTING_TO_TRUE = setOf("useNonce", "usePKCE")

    @JvmStatic
    @Parameterized.Parameters(name = "{0}")
    fun cases(): List<Array<Any>> {
      val path =
        System.getProperty("rnappauth.requestMatrix")
          ?: error("rnappauth.requestMatrix is not set; run the tests through Gradle")
      val fixture = JsonParser.parseString(File(path).readText()).asJsonObject
      // A spec method without a request (cancel) has nothing to parse.
      return fixture.getAsJsonArray("cases")
        .map { it.asJsonObject }
        .filterNot { it["request"].isJsonNull }
        .map { case ->
          arrayOf(case["id"].asString, case["nativeMethod"].asString, case.getAsJsonObject("request"))
        }
    }

    internal fun toMap(json: JsonObject): JavaOnlyMap =
      JavaOnlyMap().apply {
        for ((key, value) in json.entrySet()) {
          when {
            value.isJsonNull -> putNull(key)
            value.isJsonObject -> putMap(key, toMap(value.asJsonObject))
            value.isJsonArray -> putArray(key, toArray(value.asJsonArray))
            value.asJsonPrimitive.isBoolean -> putBoolean(key, value.asBoolean)
            value.asJsonPrimitive.isNumber -> putDouble(key, value.asDouble)
            else -> putString(key, value.asString)
          }
        }
      }

    internal fun toArray(json: JsonArray): JavaOnlyArray =
      JavaOnlyArray().apply {
        for (value in json) {
          when {
            value.isJsonNull -> pushNull()
            value.isJsonObject -> pushMap(toMap(value.asJsonObject))
            value.isJsonArray -> pushArray(toArray(value.asJsonArray))
            value.asJsonPrimitive.isBoolean -> pushBoolean(value.asBoolean)
            value.asJsonPrimitive.isNumber -> pushDouble(value.asDouble)
            else -> pushString(value.asString)
          }
        }
      }
  }

  @Test
  fun parsesTheRequestTheContractWay() {
    val input = toMap(request)
    val parsed: Any =
      when (nativeMethod) {
        "prefetchConfiguration" -> RequestParser.parsePrefetchConfiguration(input)
        "registerClient" -> RequestParser.parseRegister(input)
        "authorize" -> RequestParser.parseAuthorize(input)
        "resumePendingAuthorize" -> RequestParser.parseResumePendingAuthorize(input)
        "refresh" -> RequestParser.parseRefresh(input)
        "logout" -> RequestParser.parseLogout(input)
        "revoke" -> RequestParser.parseRevoke(input)
        else -> error("$id: unknown spec method $nativeMethod")
      }
    val fields =
      parsed.javaClass.declaredFields
        .filterNot { Modifier.isStatic(it.modifiers) || it.isSynthetic }
        .associate { field ->
          field.isAccessible = true
          field.name to field.get(parsed)
        }

    val readKeys = fields.keys.map { if (it == "connectionTimeoutMillis") "connectionTimeoutSeconds" else it }
    for (key in request.keySet()) {
      assertTrue("$id: Android does not read $key", key in readKeys || key in IOS_ONLY_KEYS)
    }

    for ((name, value) in fields) {
      if (name == "connectionTimeoutMillis") {
        val seconds: JsonElement? = request["connectionTimeoutSeconds"]
        val expected =
          when {
            seconds == null || seconds.isJsonNull -> RequestDefaults.timeoutMillis
            else -> seconds.asDouble * 1000
          }
        assertEquals("$id: $name", expected, value as Double, 0.0)
        continue
      }
      val sent: JsonElement? = request[name]
      when {
        sent == null || sent.isJsonNull -> assertEquals("$id: $name", defaultFor(name, value), value)
        sent.isJsonObject -> assertEquals("$id: $name", expectedObject(name, sent.asJsonObject), value)
        sent.isJsonArray -> assertEquals("$id: $name", sent.asJsonArray.map { it.asString }, value)
        sent.asJsonPrimitive.isBoolean -> assertEquals("$id: $name", sent.asBoolean, value)
        sent.asJsonPrimitive.isString -> assertEquals("$id: $name", sent.asString, value)
        else -> fail("$id: $name has an unexpected fixture value $sent")
      }
    }
  }

  private fun expectedObject(name: String, json: JsonObject): Any =
    when (name) {
      "serviceConfiguration" ->
        ServiceConfigurationRequest(
          authorizationEndpoint = json.string("authorizationEndpoint"),
          tokenEndpoint = json.string("tokenEndpoint"),
          registrationEndpoint = json.string("registrationEndpoint"),
          endSessionEndpoint = json.string("endSessionEndpoint"),
        )
      "customHeaders" ->
        CustomHeaders(
          authorize = json.getAsJsonObject("authorize")?.let(::stringMap),
          token = json.getAsJsonObject("token")?.let(::stringMap),
          register = json.getAsJsonObject("register")?.let(::stringMap),
        )
      else -> stringMap(json)
    }

  private fun stringMap(json: JsonObject): Map<String, String> =
    json.entrySet().filterNot { it.value.isJsonNull }.associate { it.key to it.value.asString }

  private fun JsonObject.string(key: String): String? = get(key)?.takeUnless { it.isJsonNull }?.asString

  private fun defaultFor(name: String, value: Any?): Any? =
    when {
      value is Boolean -> name in FLAGS_DEFAULTING_TO_TRUE
      name == "clientAuthMethod" -> "basic"
      else -> null
    }
}
