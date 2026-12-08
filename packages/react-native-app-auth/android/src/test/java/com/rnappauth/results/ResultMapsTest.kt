package com.rnappauth.results

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The result maps against the 10.0 column of test-fixtures/result-shapes.json. */
class ResultMapsTest {
  private val token =
    TokenFields(
      accessToken = "access",
      accessTokenExpirationTime = 1_700_000_000_000,
      idToken = "id",
      refreshToken = "refresh",
      tokenType = "Bearer",
      additionalParameters = mapOf("token_extra" to "t"),
    )
  private val authorization =
    AuthorizationFields(
      authorizationCode = "code",
      state = "state",
      scope = "openid profile",
      accessToken = "front-access",
      accessTokenExpirationTime = 1_700_000_000_000,
      idToken = "front-id",
      tokenType = "Bearer",
      additionalParameters = mapOf("session_state" to "s"),
      codeVerifier = "verifier",
      nonce = "nonce",
    )
  private val registration =
    RegistrationFields(
      clientId = "client",
      clientIdIssuedAt = 1_700_000_000,
      clientSecret = "secret",
      clientSecretExpiresAt = 1_800_000_000,
      registrationAccessToken = "registration-token",
      registrationClientUri = "https://issuer.example/register/client",
      tokenEndpointAuthMethod = "client_secret_basic",
      additionalParameters = mapOf("client_name" to "app"),
    )
  private val endSession = EndSessionFields("state", "id-token", "com.example:/logout")

  // ---- Key sets per method, from the fixture ----

  @Test
  fun keySetsMatchTheTenZeroColumn() {
    val results = shapes.getAsJsonObject("results")
    assertEquals(tenZeroKeys(results, "authorize(full exchange)"), ResultMaps.authorizeTokens(token, authorization).keys)
    assertEquals(tenZeroKeys(results, "authorize(skipCodeExchange)"), ResultMaps.authorizeCode(authorization).keys)
    assertEquals(tenZeroKeys(results, "refresh"), ResultMaps.refresh(token).keys)
    assertEquals(tenZeroKeys(results, "registerClient"), ResultMaps.register(registration).keys)
    assertEquals(tenZeroKeys(results, "logout"), ResultMaps.endSession(endSession).keys)
  }

  @Test
  fun everyValueHasTheTypeTheFixtureNames() {
    val results = shapes.getAsJsonObject("results")
    val maps =
      mapOf(
        "authorize(full exchange)" to ResultMaps.authorizeTokens(token, authorization),
        "authorize(skipCodeExchange)" to ResultMaps.authorizeCode(authorization),
        "refresh" to ResultMaps.refresh(token),
        "registerClient" to ResultMaps.register(registration),
        "logout" to ResultMaps.endSession(endSession),
      )
    for ((method, map) in maps) {
      val keys = results.getAsJsonObject(method).getAsJsonObject("keys")
      for (key in tenZeroKeys(results, method)) {
        val type = keys.getAsJsonObject(key)["type"].asString
        assertTrue("$method.$key is ${map[key]}, not $type", hasType(map[key], type))
      }
    }
  }

  // ---- Absent values (V3, V10) ----

  @Test
  fun absentValuesOmitTheirKeys() {
    val emptyToken = TokenFields(null, null, null, null, null, null)
    val emptyAuthorization = AuthorizationFields(null, null, null, null, null, null, null, null, null, null)
    assertEquals(
      mapOf("authorizeAdditionalParameters" to emptyMap<String, String>(), "tokenAdditionalParameters" to emptyMap<String, String>(), "scopes" to emptyList<String>()),
      ResultMaps.authorizeTokens(emptyToken, emptyAuthorization),
    )
    assertEquals(
      mapOf("scopes" to emptyList<String>(), "additionalParameters" to emptyMap<String, String>()),
      ResultMaps.authorizeCode(emptyAuthorization),
    )
    assertEquals(mapOf("additionalParameters" to emptyMap<String, String>()), ResultMaps.refresh(emptyToken))
    assertEquals(
      mapOf("additionalParameters" to emptyMap<String, String>()),
      ResultMaps.register(RegistrationFields(null, null, null, null, null, null, null, null)),
    )
    assertEquals(emptyMap<String, Any>(), ResultMaps.endSession(EndSessionFields(null, null, null)))
  }

  @Test
  fun aRefreshWithoutARotatedTokenOmitsRefreshToken() {
    assertFalse("refreshToken" in ResultMaps.refresh(token.copy(refreshToken = null)))
  }

  // ---- Skip exchange (V1, V2) ----

  @Test
  fun skipExchangeReturnsStateAndTheExpirationDateKey() {
    val result = ResultMaps.authorizeCode(authorization)
    assertEquals("state", result["state"])
    assertEquals("2023-11-14T22:13:20Z", result["accessTokenExpirationDate"])
    assertFalse("accessTokenExpirationTime" in result)
    assertEquals("verifier", result["codeVerifier"])
  }

  @Test
  fun codeVerifierOnlyWhenPkceWasUsed() {
    assertFalse("codeVerifier" in ResultMaps.authorizeCode(authorization.copy(codeVerifier = null)))
    assertFalse("codeVerifier" in ResultMaps.authorizeCode(authorization.copy(codeVerifier = "")))
  }

  @Test
  fun nonceOnlyWhenOneWasSent() {
    // As codeVerifier: a backend that exchanges the code checks the ID token's nonce against it.
    assertEquals("nonce", ResultMaps.authorizeCode(authorization)["nonce"])
    assertFalse("nonce" in ResultMaps.authorizeCode(authorization.copy(nonce = null)))
    assertFalse("nonce" in ResultMaps.authorizeCode(authorization.copy(nonce = "")))
    assertFalse("nonce" in ResultMaps.authorizeTokens(token, authorization))
  }

  // ---- Registration dates (#1131, V5) ----

  @Test
  fun registrationDatesAreEpochSeconds() {
    val result = ResultMaps.register(registration)
    assertEquals("2023-11-14T22:13:20Z", result["clientIdIssuedAt"])
    assertEquals("2027-01-15T08:00:00Z", result["clientSecretExpiresAt"])
  }

  @Test
  fun aSecretThatNeverExpiresHasNoExpiryDate() {
    assertFalse("clientSecretExpiresAt" in ResultMaps.register(registration.copy(clientSecretExpiresAt = 0)))
  }

  // ---- Maps and scopes (V6) ----

  @Test
  fun parameterMapsStayFlat() {
    // 9.x turned values that parse as JSON objects into nested maps.
    val json = """{"nested":{"a":1}}"""
    val result = ResultMaps.refresh(token.copy(additionalParameters = mapOf("claims" to json)))
    assertEquals(mapOf("claims" to json), result["additionalParameters"])
  }

  @Test
  fun scopesSplitOnSingleSpacesLike9x() {
    assertEquals(listOf("openid", "profile"), ResultMaps.scopes("openid profile"))
    assertEquals(emptyList<String>(), ResultMaps.scopes(null))
    assertEquals(emptyList<String>(), ResultMaps.scopes(""))
    assertEquals(listOf("a", "", "b"), ResultMaps.scopes("a  b"))
    assertEquals(listOf("a"), ResultMaps.scopes("a "))
  }

  @Test
  fun fullExchangeScopesComeFromTheAuthorizationResponse() {
    assertEquals(listOf("openid", "profile"), ResultMaps.authorizeTokens(token, authorization)["scopes"])
    assertFalse("scopes" in ResultMaps.refresh(token))
  }

  @Test
  fun datesUseTheSharedFormatInUtc() {
    assertEquals("1970-01-01T00:00:00Z", ResultMaps.formatMillis(0))
    assertEquals("2023-11-14T22:13:20Z", ResultMaps.formatMillis(1_700_000_000_999))
    assertEquals("2023-11-14T22:13:20Z", ResultMaps.formatSeconds(1_700_000_000))
  }

  private companion object {
    val shapes: JsonObject = resultShapes()
  }
}

private val DATE = Regex("""^\d{4}-\d\d-\d\dT\d\d:\d\d:\d\dZ$""")

/** Whether [value] is what the fixture's `type` names, as JS receives it. */
internal fun hasType(value: Any?, type: String): Boolean =
  when (type) {
    "string", "string|null" -> value is String
    "string(date)" -> value is String && DATE.matches(value)
    "string[]" -> value is List<*> && value.all { it is String }
    "map" -> value is Map<*, *> && value.all { (k, v) -> k is String && v is String }
    else -> error("Unknown fixture type $type")
  }

/** test-fixtures/result-shapes.json. */
internal fun resultShapes(): JsonObject =
  JsonParser.parseString(File(System.getProperty("rnappauth.resultShapes") ?: error("rnappauth.resultShapes is not set")).readText()).asJsonObject

/** Keys whose 10.0 rule is not "absent": the explicit 10.0 note when there is one, else present. */
internal fun tenZeroKeys(results: JsonObject, method: String): Set<String> =
  results.getAsJsonObject(method).getAsJsonObject("keys").entrySet()
    .filterNot { (_, rule) -> rule.asJsonObject.get("10.0")?.asString?.startsWith("absent") == true }
    .map { it.key }
    .toSet()
