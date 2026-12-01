package com.rnappauth.core

import com.rnappauth.flow.Delivery
import com.rnappauth.flow.Failure
import com.rnappauth.flow.FlowKind
import com.rnappauth.flow.Probe
import com.rnappauth.flow.RedirectOutcome
import com.rnappauth.flow.Settlement
import com.rnappauth.recovery.RecoveryStash
import com.rnappauth.requests.PrefetchConfigurationRequest
import com.rnappauth.requests.ResumePendingAuthorizeRequest
import com.rnappauth.requests.RevokeRequest
import com.rnappauth.results.AuthorizationFields
import com.rnappauth.results.ResultMaps
import com.rnappauth.results.hasType
import com.rnappauth.results.resultShapes
import com.rnappauth.results.tenZeroKeys
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** The `shape` of the resumePendingAuthorize and prefetchConfiguration rows in result-shapes.json, through the core. */
class ResultShapeRowsTest {
  private val results = resultShapes().getAsJsonObject("results")
  private val platform = FakePlatform()
  private val stash = RecoveryStash<Delivery> { it.token }
  private val core = AppAuthCore(platform, stash)

  private val resumeShape = results.getAsJsonObject("resumePendingAuthorize").getAsJsonObject("shape").getAsJsonObject("android")
  private val prefetchShape = results.getAsJsonObject("prefetchConfiguration").getAsJsonObject("shape")

  @Test
  fun resumeWithNothingToClaimResolvesTheFixtureValue() {
    assertTrue(resumeShape["nothingClaimed"].isJsonNull)
    val probe = Probe("resume")
    core.resumePendingAuthorize(resume(skipCodeExchange = false), probe::settle)
    assertEquals("null", probe.outcome)
  }

  @Test
  fun aClaimedSkipExchangeResultHasTheShapeOfTheMethodItNames() {
    val method = resumeShape.getAsJsonObject("claimed")["skipCodeExchange=true"].asString
    stash.offer(redirect())
    val probe = Probe("resume")
    core.resumePendingAuthorize(resume(skipCodeExchange = true), probe::settle)
    val map = probe.value as Map<*, *>
    assertEquals(tenZeroKeys(results, method), map.keys)
    val keys = results.getAsJsonObject(method).getAsJsonObject("keys")
    for (key in map.keys) {
      val type = keys.getAsJsonObject(key as String)["type"].asString
      assertTrue("$method.$key is ${map[key]}, not $type", hasType(map[key], type))
    }
  }

  @Test
  fun aClaimedFullExchangeResolvesWhatTheExchangeReturned() {
    assertEquals("authorize(full exchange)", resumeShape.getAsJsonObject("claimed")["skipCodeExchange=false"].asString)
    stash.offer(redirect())
    val probe = Probe("resume")
    core.resumePendingAuthorize(resume(skipCodeExchange = false), probe::settle)
    val tokens = mapOf("accessToken" to "access")
    platform.exchanges.single().done(Settlement.Success(tokens))
    assertSame(tokens, probe.value)
  }

  @Test
  fun prefetchResolvesTheFixtureValueOrRejects() {
    val android = prefetchShape.getAsJsonObject("native").getAsJsonObject("android")
    val found = Probe("found")
    core.prefetchConfiguration(prefetch("https://found.example"), found::settle)
    assertEquals(android["found"].asBoolean, found.value)

    assertEquals("rejects", android["failed"].asString)
    platform.discoveryFailure = Failure("service_configuration_fetch_error", "Connection refused")
    val failed = Probe("failed")
    core.prefetchConfiguration(prefetch("https://failed.example"), failed::settle)
    assertEquals("error:service_configuration_fetch_error", failed.outcome)
  }

  @Test
  fun revokeResolvesTheFixtureValue() {
    val android = results.getAsJsonObject("revoke").getAsJsonObject("shape").getAsJsonObject("native")["android"]
    assertTrue(android.isJsonNull)
    val probe = Probe("revoke")
    val request =
      RevokeRequest(
        issuer = null,
        revocationEndpoint = "https://issuer.example/revoke",
        clientId = "client",
        clientSecret = null,
        tokenToRevoke = "token",
        sendClientId = false,
        includeBasicAuth = false,
        connectionTimeoutMillis = 15000.0,
        dangerouslyAllowInsecureHttpRequests = false,
      )
    core.revoke(request, probe::settle)
    platform.revocations.single().done(Settlement.Success(null))
    assertEquals("null", probe.outcome)
  }

  private fun redirect(): Delivery {
    val fields =
      AuthorizationFields(
        authorizationCode = "code",
        state = "state-1",
        scope = "openid",
        accessToken = "front-access",
        accessTokenExpirationTime = 1_700_000_000_000,
        idToken = "front-id",
        tokenType = "Bearer",
        additionalParameters = mapOf("session_state" to "s"),
        codeVerifier = "verifier",
        nonce = "nonce",
      )
    val outcome = RedirectOutcome.Redirect(null, "state-1", stateMatches = true, iss = null, requestPolicy = null, result = ResultMaps.authorizeCode(fields))
    return Delivery(Any(), "state-1", FlowKind.Authorize, outcome)
  }

  private fun resume(skipCodeExchange: Boolean) =
    ResumePendingAuthorizeRequest(null, null, 15000.0, false, null, null, "basic", skipCodeExchange)

  private fun prefetch(issuer: String) =
    PrefetchConfigurationRequest(
      issuer = issuer,
      serviceConfiguration = null,
      customHeaders = null,
      additionalHeaders = null,
      connectionTimeoutMillis = 15000.0,
      dangerouslyAllowInsecureHttpRequests = false,
      warmAndPrefetchChrome = false,
      androidAllowCustomBrowsers = null,
    )
}
