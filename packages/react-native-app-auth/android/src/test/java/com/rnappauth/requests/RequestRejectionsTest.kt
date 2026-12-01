package com.rnappauth.requests

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import java.io.File

/** Each row of test-fixtures/request-rejections.json, applied to its request-matrix.json case, against the Android parser. */
@RunWith(Parameterized::class)
class RequestRejectionsTest(
  private val id: String,
  private val nativeMethod: String,
  private val request: JsonObject,
  private val expected: String,
) {
  companion object {
    @JvmStatic
    @Parameterized.Parameters(name = "{0}")
    fun rows(): List<Array<Any>> {
      val matrixFile = File(System.getProperty("rnappauth.requestMatrix") ?: error("rnappauth.requestMatrix is not set; run the tests through Gradle"))
      val cases = JsonParser.parseString(matrixFile.readText()).asJsonObject.getAsJsonArray("cases").map { it.asJsonObject }.associateBy { it["id"].asString }
      val rows = JsonParser.parseString(matrixFile.resolveSibling("request-rejections.json").readText()).asJsonObject.getAsJsonArray("rows")
      return rows.map { it.asJsonObject }.map { row ->
        val case = checkNotNull(cases[row["case"].asString]) { "request-matrix.json has no case ${row["case"]}" }
        val request = case.getAsJsonObject("request").deepCopy()
        row.getAsJsonObject("request")?.entrySet()?.forEach { (key, value) -> request.add(key, value) }
        row.getAsJsonArray("remove")?.forEach { request.remove(it.asString) }
        arrayOf(row["id"].asString, case["nativeMethod"].asString, request, row["android"].asString)
      }
    }
  }

  @Test
  fun theParserGivesTheRowsOutcome() {
    val map = RequestMatrixFixtureTest.toMap(request)
    val outcome =
      try {
        when (nativeMethod) {
          "authorize" -> RequestParser.parseAuthorize(map)
          "refresh" -> RequestParser.parseRefresh(map)
          "registerClient" -> RequestParser.parseRegister(map)
          "logout" -> RequestParser.parseLogout(map)
          "revoke" -> RequestParser.parseRevoke(map)
          else -> error("$id: no rows are expected for $nativeMethod")
        }
        "accepts"
      } catch (error: IllegalArgumentException) {
        "rejects"
      }
    assertEquals(id, expected, outcome)
  }
}
