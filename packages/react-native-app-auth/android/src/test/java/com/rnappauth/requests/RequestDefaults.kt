package com.rnappauth.requests

import com.google.gson.JsonParser
import java.io.File

/** The Android column of test-fixtures/request-defaults.json, which sits next to the request matrix. */
internal object RequestDefaults {
  private val fixture by lazy {
    val matrix = System.getProperty("rnappauth.requestMatrix") ?: error("rnappauth.requestMatrix is not set; run the tests through Gradle")
    JsonParser.parseString(File(matrix).resolveSibling("request-defaults.json").readText()).asJsonObject
  }

  val timeoutSeconds: Double get() = fixture.getAsJsonObject("connectionTimeoutSeconds")["android"].asDouble
  val timeoutMillis: Double get() = timeoutSeconds * 1000
}
