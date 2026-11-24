package com.rnappauth

import com.google.gson.JsonParser
import com.rnappauth.core.AppAuthCore
import com.rnappauth.flow.FlowCoordinator
import com.rnappauth.protocol.Failures
import com.rnappauth.protocol.Revocation
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/**
 * The codes the Android module can reject with, besides a provider's OAuth error, against the codes
 * in test-fixtures/result-shapes.json whose `platforms` list Android.
 */
class ErrorCodesTest {
  @Test
  fun theAndroidCodesAreTheFixtureCodesForAndroid() {
    val android =
      setOf(
        FlowCoordinator.IN_PROGRESS, FlowCoordinator.USER_CANCELLED, FlowCoordinator.FLOW_CANCELLED, FlowCoordinator.BROWSER_NOT_FOUND,
        FlowCoordinator.AUTHENTICATION_ERROR, FlowCoordinator.AUTHENTICATION_FAILED, FlowCoordinator.END_SESSION_FAILED,
        AppAuthCore.CONFIGURATION_ERROR, Failures.SERVICE_CONFIGURATION_FETCH_ERROR, Failures.TOKEN_EXCHANGE_FAILED,
        Failures.TOKEN_REFRESH_FAILED, Failures.REGISTRATION_FAILED, Failures.RUN_TIME_EXCEPTION, Revocation.REVOKE_FAILED,
      )
    assertEquals(fixtureCodes().filterValues { "android" in it }.keys.sorted(), android.sorted())
  }

  /** A code written inline at a rejection would bypass the list above. */
  @Test
  fun everyRejectionUsesANamedCode() {
    val inline = Regex("""(Failure|reject)\(\s*"""")
    val offenders =
      File(checkNotNull(System.getProperty("rnappauth.mainSources"))).walk().filter { it.extension == "kt" || it.extension == "java" }
        .flatMap { file -> file.readLines().withIndex().filter { inline.containsMatchIn(it.value) }.map { "${file.name}:${it.index + 1}" } }
        .toList()
    assertEquals(emptyList<String>(), offenders)
  }

  private fun fixtureCodes(): Map<String, List<String>> {
    val path = System.getProperty("rnappauth.resultShapes") ?: error("rnappauth.resultShapes is not set")
    val codes = JsonParser.parseString(File(path).readText()).asJsonObject.getAsJsonObject("errors").getAsJsonObject("codes")
    return codes.entrySet().associate { (code, row) -> code to row.asJsonObject.getAsJsonArray("platforms").map { it.asString } }
  }
}
