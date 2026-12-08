import XCTest
@testable import RNAppAuthCore

/// Every sequence of test-fixtures/flow-sequences.json that runs on iOS, on each binding, and the
/// seeded random run.
@MainActor
final class FlowSequencesTests: XCTestCase {
  /// The rows that need Android's recovery or its Auth Tab result codes. A new Android-only row
  /// must be added here on purpose.
  static let androidOnly: Set<String> = [
    "process-death-before-redirect-then-resume-twice",
    "process-death-before-redirect-skip-exchange",
    "auth-tab-verification-failed",
    "auth-tab-verification-timed-out",
    "unknown-result-code",
    "second-process-death-then-resume",
    "reload-before-redirect-then-resume",
    "orphan-survives-reload",
    // The redirect receiver is Android's; iOS takes a URL through AppAuthCoreTests' URL path cases.
    "stateless-redirect-rejects-the-waiting-logout",
    "stateless-error-redirect-rejects-the-waiting-authorize",
  ]

  func testSkipsExactlyTheAndroidOnlyRows() throws {
    let fixture = try FlowFixture.load()
    var skipped: Set<String> = []
    for sequence in fixture.sequences where !(try fixture.platforms(sequence).contains("ios")) {
      skipped.insert(sequence.id)
    }
    XCTAssertEqual(skipped, Self.androidOnly)
  }

  func testRunsEverySequenceOnTheCoordinator() throws {
    try runSequences { CoordinatorHarness() }
  }

  func testRunsEverySequenceThroughTheCore() throws {
    try runSequences { CoreHarness() }
  }

  func testKeepsTheInvariantsOnRandomSequences() throws {
    try runRandom("coordinator") { CoordinatorHarness() }
  }

  func testKeepsTheInvariantsOnRandomSequencesThroughTheCore() throws {
    try runRandom("core") { CoreHarness() }
  }

  func testTheModelPredictsEveryIOSSequence() throws {
    let fixture = try FlowFixture.load()
    for sequence in fixture.sequences where try fixture.platforms(sequence).contains("ios") {
      let model = FlowModel()
      for (index, event) in try fixture.events(sequence).enumerated() { try model.step(event, index) }
      let problems = try FlowSequenceRunner.check(fixture, sequence, model.result())
      XCTAssert(problems.isEmpty, "\(sequence.id):\n\(problems.joined(separator: "\n"))")
    }
  }

  /// Runs every iOS sequence. A runner error inside a sequence (a thrown error, a missing key, a
  /// harness failure) fails that sequence with its id as the prefix, and the loop goes on, so one
  /// failing sequence never hides the others.
  private func runSequences(_ newHarness: () -> FlowHarness) throws {
    let fixture = try FlowFixture.load()
    var ran = 0
    for sequence in fixture.sequences {
      do {
        guard try fixture.platforms(sequence).contains("ios") else { continue }
        ran += 1
        let result = try FlowSequenceRunner(newHarness()).run(fixture.events(sequence))
        let problems = try FlowSequenceRunner.check(fixture, sequence, result)
        XCTAssert(problems.isEmpty, "\(sequence.id):\n\(problems.joined(separator: "\n"))")
      } catch {
        XCTFail("\(sequence.id): runner error: \(error)")
      }
    }
    XCTAssertEqual(ran, fixture.sequences.count - Self.androidOnly.count)
  }

  /// The fixture's seeded random run: I1–I8, the settlement codes and the reference model after
  /// every event, with a floor on how often each state, event and rare situation is reached.
  private func runRandom(_ binding: String, _ newHarness: () -> FlowHarness) throws {
    let fixture = try FlowFixture.load()
    let randomized = fixture.randomized
    let count = try XCTUnwrap(randomized["count"] as? Int)
    let minEvents = try XCTUnwrap(randomized["minEvents"] as? Int)
    let maxEvents = try XCTUnwrap(randomized["maxEvents"] as? Int)
    let seed = ProcessInfo.processInfo.environment["RNAPPAUTH_FLOW_SEED"].flatMap(UInt64.init) ?? 20_261_023
    let codes = try Self.iosCodes()
    let reach = Reach()
    for index in 0..<count {
      let sequenceSeed = seed &+ UInt64(index)
      var random = SeededRandom(seed: sequenceSeed)
      do {
        _ = try FlowSequenceRunner.runRandom(
          newHarness(), &random, minEvents: minEvents, maxEvents: maxEvents, allowedCodes: codes, reach: reach)
      } catch {
        XCTFail("Random sequence \(index) failed; seed \(sequenceSeed) (RNAPPAUTH_FLOW_SEED=\(seed))\n\(error)")
        return
      }
    }
    print("Flow reach (\(binding), seed \(seed)): \(reach)")
    // Validating is never observable between events, and orphaned is Android's. resultCode is
    // Android's too.
    let states = fixture.states.filter { $0 != "validating" && $0 != "orphaned" }
    let events = FlowFixture.params.keys.filter { $0 != "resultCode" }
    let short =
      states.filter { reach.states[$0, default: 0] < Self.stateFloor }.map { "state \($0)" }
      + events.sorted().filter { reach.events[$0, default: 0] < Self.eventFloor }.map { "event \($0)" }
      + Self.situations.filter { reach.situations[$0, default: 0] < Self.situationFloor }.map { "situation \($0)" }
    XCTAssert(short.isEmpty, "Reached too rarely with seed \(seed): \(short)\n\(reach)")
  }

  private static let stateFloor = 50
  private static let eventFloor = 30
  private static let situationFloor = 10
  private static let situations = ["previousLaunch", "secondReset", "discoveryPending", "refusedStart", "exchangeStarted"]

  /// The codes iOS rejects with, from result-shapes.json, plus the OAuth codes the run uses.
  static func iosCodes() throws -> Set<String> {
    let root = try XCTUnwrap(loadFixtureJSON("result-shapes.json") as? [String: Any])
    let errors = try XCTUnwrap(root["errors"] as? [String: Any])
    let codes = try XCTUnwrap(errors["codes"] as? [String: [String: Any]])
    let ios = codes.filter { ($0.value["platforms"] as? [String])?.contains("ios") == true }.keys
    return Set(ios).union(["access_denied", "invalid_grant"])
  }
}

/// The reader itself: strict about everything it does not know.
@MainActor
final class FlowFixtureTests: XCTestCase {
  func testNamesTheCoordinatorsStatesAndEvents() throws {
    let fixture = try FlowFixture.load()
    // iOS has every state but Android's orphaned one.
    XCTAssertEqual(fixture.states.filter { $0 != "orphaned" }, FlowState.allCases.map(\.rawValue))
    XCTAssert(fixture.states.contains("orphaned"))
    XCTAssertEqual(fixture.eventNames, Set(FlowFixture.params.keys))
    XCTAssertEqual(fixture.expectationKeys, FlowFixture.knownExpectations)
  }

  func testRejectsAnUnknownEventParameterValueExpectationKeyOrPlatform() throws {
    let fixture = try FlowFixture.load()
    func sequence(_ json: String) -> FixtureSequence {
      try! JSONSerialization.jsonObject(with: Data(json.utf8)) as! FixtureSequence
    }
    XCTAssertThrowsError(try fixture.events(sequence(#"{"id":"x","events":["teleport"],"expect":{}}"#)))
    XCTAssertThrowsError(try fixture.events(sequence(#"{"id":"x","events":[{"redirect":{"colour":"blue"}}],"expect":{}}"#)))
    XCTAssertThrowsError(try fixture.events(sequence(#"{"id":"x","events":[{"redirect":{"state":"maybe"}}],"expect":{}}"#)))
    XCTAssertThrowsError(try fixture.events(sequence(#"{"id":"x","events":[{"userCancel":{"launch":"next"}}],"expect":{}}"#)))
    XCTAssertThrowsError(try fixture.expectations(sequence(#"{"id":"x","events":[],"expect":{"vibes":1}}"#)))
    XCTAssertThrowsError(try fixture.platforms(sequence(#"{"id":"x","platforms":["web"],"events":[],"expect":{}}"#)))
    XCTAssertThrowsError(try fixture.platforms(sequence(#"{"id":"x","platforms":[],"events":[],"expect":{}}"#)))
    XCTAssertThrowsError(try fixture.platforms(sequence(#"{"id":"x","colour":"blue","events":[],"expect":{}}"#)))
    XCTAssertEqual(try fixture.platforms(sequence(#"{"id":"x","events":[],"expect":{}}"#)), ["android", "ios"])
  }

  func testAWrongExpectationFails() throws {
    let fixture = try FlowFixture.load()
    var sequence = try XCTUnwrap(fixture.sequences.first { $0.id == "authorize-happy-path" })
    var expect = try XCTUnwrap(sequence["expect"] as? [String: Any])
    expect["exchanges"] = 2
    sequence["expect"] = expect
    let result = try FlowSequenceRunner(CoordinatorHarness()).run(fixture.events(sequence))
    XCTAssertEqual(try FlowSequenceRunner.check(fixture, sequence, result), ["exchanges: expected 2, got 1"])
  }

  func testFailsOnAResultCodeEvent() throws {
    let fixture = try FlowFixture.load()
    let sequence = try XCTUnwrap(fixture.sequences.first { $0.id == "unknown-result-code" })
    XCTAssertThrowsError(try FlowSequenceRunner(CoordinatorHarness()).run(fixture.events(sequence)))
  }
}
