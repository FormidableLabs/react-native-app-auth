package com.rnappauth.flow

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import java.io.File
import kotlin.random.Random

/** Every sequence in test-fixtures/flow-sequences.json against the coordinator. */
@RunWith(Parameterized::class)
class FlowSequencesTest(private val id: String, private val sequence: JsonObject) {
  @Test
  fun runsTheSequence() {
    runSequence(fixture, id, sequence) { CoordinatorHarness() }
  }

  companion object {
    internal val fixture = FlowFixture.load()

    /**
     * Runs one sequence and checks it. A runner error (a thrown error, a missing key, a harness
     * failure) fails this sequence with its id as the prefix; each sequence is its own test, so
     * the others still run.
     */
    internal fun runSequence(fixture: FlowFixture, id: String, sequence: JsonObject, newHarness: () -> FlowHarness) {
      val problems =
        try {
          assertTrue("does not run on Android", "android" in fixture.platforms(sequence))
          val result = FlowSequenceRunner(newHarness()).run(fixture.events(sequence))
          FlowSequenceRunner.check(fixture, sequence, result)
        } catch (error: Throwable) {
          throw AssertionError("$id: runner error: ${error.message}", error)
        }
      assertTrue("$id:\n${problems.joinToString("\n")}", problems.isEmpty())
    }

    @JvmStatic
    @Parameterized.Parameters(name = "{0}")
    fun sequences(): List<Array<Any>> = fixture.sequences.filter { "android" in fixture.platforms(it) }.map { arrayOf(it.id, it) }
  }
}

class FlowFixtureTest {
  private val fixture = FlowSequencesTest.fixture

  @Test
  fun namesTheCoordinatorsStatesAndEvents() {
    assertEquals(fixture.states, FlowState.entries.map { with(FlowSequenceRunner) { it.fixtureName() } })
    assertEquals(fixture.eventNames, FlowFixture.PARAMS.keys)
    assertEquals(fixture.expectationKeys, FlowFixture.KNOWN_EXPECTATIONS)
  }

  @Test
  fun rejectsAnUnknownEventParameterOrExpectation() {
    fun sequence(json: String) = com.google.gson.JsonParser.parseString(json).asJsonObject
    val unknownEvent = sequence("""{"id":"x","events":["teleport"],"expect":{}}""")
    val unknownParam = sequence("""{"id":"x","events":[{"redirect":{"colour":"blue"}}],"expect":{}}""")
    val unknownValue = sequence("""{"id":"x","events":[{"redirect":{"state":"maybe"}}],"expect":{}}""")
    val unknownLaunch = sequence("""{"id":"x","events":[{"userCancel":{"launch":"next"}}],"expect":{}}""")
    val unknownExpectation = sequence("""{"id":"x","events":[],"expect":{"vibes":1}}""")
    for (bad in listOf(unknownEvent, unknownParam, unknownValue, unknownLaunch)) {
      assertTrue(runCatching { fixture.events(bad) }.isFailure)
    }
    assertTrue(runCatching { fixture.expectations(unknownExpectation) }.isFailure)
  }

  @Test
  fun readsThePlatformsStrictly() {
    fun sequence(json: String) = com.google.gson.JsonParser.parseString(json).asJsonObject
    assertEquals(setOf("android", "ios"), fixture.platforms(sequence("""{"id":"x"}""")))
    assertEquals(setOf("android"), fixture.platforms(sequence("""{"id":"x","platforms":["android"]}""")))
    assertTrue(runCatching { fixture.platforms(sequence("""{"id":"x","platforms":["web"]}""")) }.isFailure)
    assertTrue(runCatching { fixture.platforms(sequence("""{"id":"x","platforms":[]}""")) }.isFailure)
  }

  @Test
  fun theModelPredictsEveryAndroidSequence() {
    val problems =
      fixture.sequences.filter { "android" in fixture.platforms(it) }.flatMap { sequence ->
        val model = FlowModel(android = true)
        fixture.events(sequence).forEachIndexed { index, event -> model.step(event, index) }
        FlowSequenceRunner.check(fixture, sequence, model.result()).map { "${sequence.id}: $it" }
      }
    assertTrue(problems.joinToString("\n"), problems.isEmpty())
  }

  @Test
  fun aWrongExpectationFails() {
    val sequence = fixture.sequences.first { it.id == "authorize-happy-path" }.deepCopy()
    sequence.getAsJsonObject("expect").addProperty("exchanges", 2)
    val result = FlowSequenceRunner(CoordinatorHarness()).run(fixture.events(sequence))
    assertEquals(listOf("exchanges: expected 2, got 1"), FlowSequenceRunner.check(fixture, sequence, result))
  }
}

/**
 * The fixture's seeded random run for each binding: I1–I8, the settlement codes and the reference
 * model after every event, with a floor on how often each state, event and rare situation is reached.
 */
class FlowRandomSequencesTest {
  @Test
  fun keepsTheInvariantsOnRandomSequences() {
    runRandom("coordinator") { CoordinatorHarness() }
  }

  @Test
  fun keepsTheInvariantsOnRandomSequencesThroughTheCore() {
    runRandom("core") { com.rnappauth.core.CoreHarness() }
  }

  companion object {
    /** The codes Android rejects with, from result-shapes.json, plus the OAuth codes the run uses. */
    internal val androidCodes: Set<String> by lazy {
      val path = System.getProperty("rnappauth.resultShapes") ?: error("rnappauth.resultShapes is not set")
      val codes = JsonParser.parseString(File(path).readText()).asJsonObject.getAsJsonObject("errors").getAsJsonObject("codes")
      codes.entrySet().filter { (_, code) -> code.asJsonObject.getAsJsonArray("platforms").any { it.asString == "android" } }.map { it.key }.toSet() +
        setOf("access_denied", "invalid_grant")
    }

    internal fun runRandom(binding: String, newHarness: () -> FlowHarness): Reach {
      val randomized = FlowSequencesTest.fixture.randomized
      val count = randomized.get("count").asInt
      val seed = System.getProperty("rnappauth.flowSeed")?.toLong() ?: 20261023L
      val reach = Reach()
      for (index in 0 until count) {
        val sequenceSeed = seed + index
        try {
          FlowSequenceRunner.runRandom(
            newHarness(),
            Random(sequenceSeed),
            randomized.get("minEvents").asInt,
            randomized.get("maxEvents").asInt,
            androidCodes,
            reach,
          )
        } catch (error: Throwable) {
          throw AssertionError("Random sequence $index failed; seed $sequenceSeed (-Prnappauth.flowSeed=$seed)\n${error.message}", error)
        }
      }
      println("Flow reach ($binding, seed $seed): $reach")
      val androidStates = FlowSequencesTest.fixture.states
      val short =
        androidStates.filter { (reach.states[it] ?: 0) < STATE_FLOOR && it != "validating" }.map { "state $it" } +
          FlowFixture.PARAMS.keys.filter { (reach.events[it] ?: 0) < EVENT_FLOOR }.map { "event $it" } +
          SITUATIONS.filter { (reach.situations[it] ?: 0) < SITUATION_FLOOR }.map { "situation $it" }
      assertTrue("Reached too rarely with seed $seed: $short\n$reach", short.isEmpty())
      return reach
    }

    // Validating is never observable between events: validation runs inside the delivering event.
    private const val STATE_FLOOR = 50
    private const val EVENT_FLOOR = 30
    private const val SITUATION_FLOOR = 10
    private val SITUATIONS = listOf("previousLaunch", "secondReset", "discoveryPending", "refusedStart", "resumeClaimed", "exchangeStarted")
  }
}

/** The same sequences and random run through the module core over a fake platform (I6). */
@RunWith(Parameterized::class)
class FlowSequencesThroughCoreTest(private val id: String, private val sequence: JsonObject) {
  @Test
  fun runsTheSequence() {
    FlowSequencesTest.runSequence(FlowSequencesTest.fixture, id, sequence) { com.rnappauth.core.CoreHarness() }
  }

  companion object {
    @JvmStatic
    @Parameterized.Parameters(name = "{0}")
    fun sequences(): List<Array<Any>> = FlowSequencesTest.sequences()
  }
}
