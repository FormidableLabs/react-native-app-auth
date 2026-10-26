import Foundation
@testable import RNAppAuthCore

/// What a run produced, in the fixture's terms.
struct RunResult {
  let settled: Probe?
  let earlierSettled: [Probe]
  let secondStart: Probe?
  let exchanges: [ExchangeRecord]
  let ignored: Int
  let resumes: [Probe]
  let cancelReturned: [Bool]
  let finalState: FlowState
}

/// Drives a `FlowHarness` through a sequence with iOS semantics, modelling the world around it: the
/// session of each launch, and the provider's code and request `state` per authorization attempt.
/// Unlike Android, nothing outlives a process death: the sessions die with the process, so a later
/// browser event has no launch to come from.
@MainActor
final class FlowSequenceRunner {
  static let expectedIssuer = "https://issuer.example"
  static let afterSettled: Set<String> = ["presented", "presentFailed", "redirect", "userCancel", "cancel", "lateEvent"]

  private let harness: FlowHarness
  private let invariants: Bool
  private var calls = 0
  private var attempt = 0
  private var attemptKind = FlowKind.authorize
  private var processDeaths = 0
  private var runnerIgnored = 0
  private var attemptState: String { "state-\(attempt)" }
  // The kind of the accepted launch before the current one, for results addressed to it.
  private var previousKind: FlowKind?

  /// The launch a session result was produced for: its attempt number and flow kind.
  private struct Launch {
    let attempt: Int
    let kind: FlowKind
    var state: String { "state-\(attempt)" }
  }

  private var settledProbe: Probe?
  private var startProbes: [Probe] = []
  private var secondStart: Probe?
  private var resumes: [Probe] = []
  private var cancelReturned: [Bool] = []

  // Probes created since the last process death; earlier promises died with their process.
  private var liveProbes: [Probe] = []

  init(_ harness: FlowHarness, invariants: Bool = false) {
    self.harness = harness
    self.invariants = invariants
  }

  func run(_ events: [FlowEvent]) throws -> RunResult {
    for (index, event) in events.enumerated() {
      try step(event, index)
    }
    if invariants { try checkEnd() }
    return RunResult(
      settled: settledProbe,
      earlierSettled: Array(startProbes.dropLast()),
      secondStart: secondStart,
      exchanges: harness.exchanges,
      ignored: harness.ignored + runnerIgnored,
      resumes: resumes,
      cancelReturned: cancelReturned,
      finalState: harness.state)
  }

  func step(_ event: FlowEvent, _ index: Int) throws {
    let before = harness.state
    let ignoredBefore = harness.ignored + runnerIgnored
    let settlementsBefore = liveProbes.map(\.settlements)
    let exchangesBefore = harness.exchanges.count
    switch event.name {
    case "start":
      let probe = start(event, "start@\(index)")
      settledProbe = probe
      startProbes.append(probe)
    case "startAgain":
      secondStart = start(event, "startAgain@\(index)")
    case "presented":
      if !harness.presented(state: attemptState) { runnerIgnored += 1 }
    case "presentFailed":
      let failure: LaunchFailure =
        event.params["reason"] == "sessionStartFailed"
        ? .startFailed(message: "The session could not start") : .browserNotFound(message: "No browser")
      if !harness.presentFailed(failure) { runnerIgnored += 1 }
    case "redirect":
      let launch = try launch(event, index)
      deliver(redirectOutcome(event.params, launch), launch)
    case "lateEvent":
      deliver(redirectOutcome(["state": "match"], current), current)
    case "userCancel":
      deliver(.userCancelled(message: "User cancelled flow"), try launch(event, index))
    case "resultCode":
      // An Auth Tab result code is Android's; a sequence that has one must not run on iOS.
      throw FixtureError("resultCode@\(index) in a sequence that runs on iOS")
    case "cancel":
      cancelReturned.append(harness.cancel())
    case "exchange":
      try require(
        harness.state == .exchanging && harness.hasPendingExchange, "exchange@\(index) while the coordinator is \(harness.state)")
      let settlement: Settlement =
        event.params["result"] == "error"
        ? .rejected(Failure(code: event.params["code"] ?? "invalid_grant", message: "Exchange failed")) : .success("tokens")
      harness.finishExchange(settlement)
    case "processDeath":
      processDeaths += 1
      harness.processDeath()
      liveProbes.removeAll()
      startProbes.removeAll()
      settledProbe = nil
    case "resume":
      let probe = Probe("resume@\(index)")
      liveProbes.append(probe)
      resumes.append(probe)
      harness.resume(probe: probe)
      // I7: a live flow's result is never claimed. On iOS nothing is ever claimed.
      if invariants { try require(probe.outcome == "null", "I7: resume@\(index) returned \(probe.outcome) while \(before)") }
    case "concurrentRefresh":
      let probe = Probe("refresh@\(index)")
      liveProbes.append(probe)
      calls += 1
      harness.concurrentRefresh(options: .forCall(calls), probe: probe)
    default:
      throw FixtureError("Unknown event \(event.name)")
    }
    guard invariants else { return }
    try require(liveProbes.allSatisfy { $0.settlements <= 1 }, "I1: a promise settled twice after \(event.name)@\(index): \(liveProbes)")
    let codes = Dictionary(grouping: harness.exchanges, by: \.code).mapValues(\.count)
    try require(codes.values.allSatisfy { $0 <= 1 }, "I2: a code was exchanged twice after \(event.name)@\(index): \(codes)")
    if before == .settled && Self.afterSettled.contains(event.name) {
      // I5: nothing changes once the flow has settled.
      try require(harness.state == .settled, "I5: \(event.name)@\(index) moved a settled flow to \(harness.state)")
      try require(harness.exchanges.count == exchangesBefore, "I5: \(event.name)@\(index) started an exchange")
      try require(
        liveProbes.prefix(settlementsBefore.count).map(\.settlements) == settlementsBefore,
        "I5: \(event.name)@\(index) settled a promise")
      try require(harness.ignored + runnerIgnored > ignoredBefore, "I5: \(event.name)@\(index) was not ignored")
    }
  }

  private func start(_ event: FlowEvent, _ label: String) -> Probe {
    let kind: FlowKind = event.params["flow"] == "logout" ? .logout : .authorize
    let skip = event.params["skipCodeExchange"] == "true"
    let policy = IssuerPolicy(expectedIssuer: Self.expectedIssuer, required: event.params["issRequired"] == "true")
    let probe = Probe(label)
    liveProbes.append(probe)
    calls += 1
    harness.start(kind: kind, skipCodeExchange: skip, policy: policy, options: .forCall(calls), probe: probe)
    if probe.settlements == 0 {
      // Accepted: the session this flow opens belongs to a new attempt with its own code.
      if attempt > 0 { previousKind = attemptKind }
      attempt += 1
      attemptKind = kind
    }
    return probe
  }

  private var current: Launch { Launch(attempt: attempt, kind: attemptKind) }

  private func launch(_ event: FlowEvent, _ index: Int) throws -> Launch {
    guard event.params["launch"] == "previous" else { return current }
    guard let kind = previousKind else {
      throw FixtureError("\(event.name)@\(index) names a previous launch, but fewer than two were accepted")
    }
    return Launch(attempt: attempt - 1, kind: kind)
  }

  private func redirectOutcome(_ params: [String: String], _ launch: Launch) -> RedirectOutcome {
    let iss: String?
    switch params["iss"] {
    case "match": iss = Self.expectedIssuer
    case "mismatch": iss = "https://attacker.example"
    default: iss = nil
    }
    let error = params["error"].map { RedirectError(code: $0, message: "The provider returned \($0)") }
    let state: String?
    switch params["state"] ?? "match" {
    case "match": state = launch.state
    case "mismatch": state = "state-from-elsewhere"
    default: state = nil
    }
    return .redirect(
      Redirect(error: error, state: state, iss: iss, result: "result:code-\(launch.attempt)", response: "code-\(launch.attempt)"))
  }

  private func deliver(_ outcome: RedirectOutcome, _ launch: Launch) {
    // Produced by that launch's session, so addressed to it.
    if !harness.deliver(Delivery(launchState: launch.state, kind: launch.kind, outcome: outcome)) { runnerIgnored += 1 }
  }

  func checkEnd() throws {
    let unsettled = liveProbes.filter { $0.settlements == 0 }
    if harness.state.isLive {
      try require(unsettled.count == 1, "I1: with a live flow exactly one promise is pending, not \(unsettled)")
    } else {
      try require(unsettled.isEmpty, "I1: no live flow, yet promises are pending: \(unsettled)")
    }
    try require(processDeaths <= 1, "More than one processDeath")
  }

  /// Checks a run against a sequence's expectations; returns the mismatches.
  static func check(_ fixture: FlowFixture, _ sequence: FixtureSequence, _ result: RunResult) throws -> [String] {
    var problems: [String] = []
    let expect = try fixture.expectations(sequence)
    func mismatch<T: Equatable>(_ what: String, _ expected: T?, _ actual: T?) {
      if expected != actual { problems.append("\(what): expected \(expected.map { "\($0)" } ?? "nil"), got \(actual.map { "\($0)" } ?? "nil")") }
    }
    if let settled = expect["settled"] as? [String: Any] {
      if let probe = result.settled {
        mismatch("settled.count", settled["count"] as? Int, probe.settlements)
        mismatch("settled.kind", settled["kind"] as? String, probe.code == nil ? "ok" : "error")
        if let code = settled["code"] { mismatch("settled.code", code as? String, probe.code) }
      } else {
        problems.append("settled: no start after the last process death")
      }
    }
    if let earlier = expect["earlierSettled"] {
      guard let earlier = earlier as? [[String: Any]] else { throw FixtureError("earlierSettled is not a list in \(sequence.id)") }
      mismatch("earlierSettled.size", earlier.count, result.earlierSettled.count)
      for (i, (settled, probe)) in zip(earlier, result.earlierSettled).enumerated() {
        mismatch("earlierSettled[\(i)].count", settled["count"] as? Int, probe.settlements)
        mismatch("earlierSettled[\(i)].kind", settled["kind"] as? String, probe.code == nil ? "ok" : "error")
        if let code = settled["code"] { mismatch("earlierSettled[\(i)].code", code as? String, probe.code) }
      }
    }
    if let second = expect["secondStart"] as? [String: Any] {
      mismatch("secondStart.code", second["code"] as? String, result.secondStart?.code)
      mismatch("secondStart.count", 1, result.secondStart?.settlements)
    }
    if let exchanges = expect["exchanges"] { mismatch("exchanges", exchanges as? Int, result.exchanges.count) }
    if let ignored = expect["ignored"] { mismatch("ignored", ignored as? Int, result.ignored) }
    if let resume = expect["resume"] { mismatch("resume", resume as? [String], result.resumes.map(\.outcome)) }
    if let returned = expect["cancelReturned"] { mismatch("cancelReturned", returned as? [Bool], result.cancelReturned) }
    if let unchanged = expect["exchangeOptionsUnchanged"] {
      let actual = !result.exchanges.isEmpty && result.exchanges.allSatisfy { $0.used == $0.expected }
      mismatch("exchangeOptionsUnchanged", unchanged as? Bool, actual)
    }
    if let final = expect["finalState"] { mismatch("finalState", final as? String, result.finalState.rawValue) }
    return problems
  }

  // MARK: - The seeded random run

  /// Events a random sequence draws from: the fixture's vocabulary without `resultCode` and
  /// `exchange`, which comes only while an exchange is in flight.
  static let pickable = [
    "start", "start", "startAgain", "presented", "presented", "presentFailed", "redirect", "redirect",
    "userCancel", "cancel", "processDeath", "resume", "resume", "concurrentRefresh", "lateEvent",
  ]

  /// A random sequence of `minEvents`...`maxEvents` events with at most one `processDeath`,
  /// generated one event at a time against the running harness so `exchange` can follow the real
  /// state, with the invariants checked after every event.
  static func runRandom(_ harness: FlowHarness, _ random: inout SeededRandom, minEvents: Int, maxEvents: Int) throws -> [FlowEvent] {
    let runner = FlowSequenceRunner(harness, invariants: true)
    var events: [FlowEvent] = []
    let length = Int.random(in: minEvents...maxEvents, using: &random)
    var died = false
    while events.count < length {
      let event = randomEvent(&random, harness, died: died)
      if event.name == "processDeath" { died = true }
      events.append(event)
      do {
        try runner.step(event, events.count - 1)
      } catch {
        throw FixtureError("\(error)\nEvents: \(events)")
      }
    }
    do {
      try runner.checkEnd()
    } catch {
      throw FixtureError("\(error)\nEvents: \(events)")
    }
    return events
  }

  private static func randomEvent(_ random: inout SeededRandom, _ harness: FlowHarness, died: Bool) -> FlowEvent {
    if harness.hasPendingExchange && harness.state == .exchanging && Int.random(in: 0..<3, using: &random) == 0 {
      return Bool.random(using: &random)
        ? FlowEvent(name: "exchange", params: ["result": "ok"])
        : FlowEvent(name: "exchange", params: ["result": "error", "code": "invalid_grant"])
    }
    let names = pickable.filter { $0 != "processDeath" || !died }
    let name = names.randomElement(using: &random)!
    switch name {
    case "start", "startAgain":
      return FlowEvent(
        name: name,
        params: [
          "flow": Int.random(in: 0..<4, using: &random) == 0 ? "logout" : "authorize",
          "skipCodeExchange": String(Bool.random(using: &random)),
          "issRequired": String(Bool.random(using: &random)),
        ])
    case "presentFailed":
      return FlowEvent(name: name, params: ["reason": ["browserNotFound", "sessionStartFailed"].randomElement(using: &random)!])
    case "redirect":
      var params = [
        "state": ["match", "match", "mismatch", "absent"].randomElement(using: &random)!,
        "iss": ["match", "mismatch", "absent"].randomElement(using: &random)!,
      ]
      if Int.random(in: 0..<4, using: &random) == 0 { params["error"] = "access_denied" }
      return FlowEvent(name: name, params: params)
    default:
      return FlowEvent(name: name)
    }
  }
}

extension FlowState {
  var isLive: Bool { self == .launching || self == .awaitingRedirect || self == .validating || self == .exchanging }
}

/// SplitMix64: a small seeded generator, so a failing random sequence can be repeated.
struct SeededRandom: RandomNumberGenerator {
  private var state: UInt64

  init(seed: UInt64) { state = seed }

  mutating func next() -> UInt64 {
    state &+= 0x9E37_79B9_7F4A_7C15
    var z = state
    z = (z ^ (z >> 30)) &* 0xBF58_476D_1CE4_E5B9
    z = (z ^ (z >> 27)) &* 0x94D0_49BB_1331_11EB
    return z ^ (z >> 31)
  }
}
