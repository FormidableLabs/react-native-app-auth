package com.rnappauth

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/**
 * The state machine and the module core are plain Kotlin: no Android, AndroidX or React Native
 * imports, so the shared fixture and the isolation tests run on the JVM.
 */
class ArchitectureTest {
  @Test
  fun theCoordinatorAndTheCoreHaveNoPlatformImports() {
    val sources = File(checkNotNull(System.getProperty("rnappauth.mainSources")))
    val pure =
      listOf("flow", "core", "recovery").flatMap { File(sources, "com/rnappauth/$it").walk().filter(File::isFile).toList() } +
        File(sources, "com/rnappauth/results/ResultMaps.kt") +
        File(sources, "com/rnappauth/protocol/Parameters.kt") +
        File(sources, "com/rnappauth/requests/Requests.kt") +
        listOf("BrowserPath.kt", "RedirectReceivers.kt", "AuthTabRedirect.kt", "AuthTabResultKeys.kt", "RedirectForwarding.kt").map { File(sources, "com/rnappauth/browser/$it") }
    val forbidden = Regex("""^import (android|androidx|com\.facebook|net\.openid)\.""", RegexOption.MULTILINE)
    val offenders = pure.filter { forbidden.containsMatchIn(it.readText()) }.map { it.name }
    assertEquals(emptyList<String>(), offenders)
    assertEquals(true, pure.size >= 11 && pure.all(File::isFile))
  }
}
