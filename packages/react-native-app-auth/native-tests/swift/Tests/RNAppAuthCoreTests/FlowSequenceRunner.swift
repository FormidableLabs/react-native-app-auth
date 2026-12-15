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
/// Unlike Android, nothing outlives a process death or a reload: the sessions die with the module,
/// so a later browser event has no launch to come from.
///
/// With `invariants` on (the random run), every event is also checked against I1–I8 and against a
/// `FlowModel`, and every rejection code must be one of `allowedCodes`.
@MainActor
final class FlowSequenceRunner {
  static let expectedIssuer = "https://issuer.example"
  static let afterSettled: Set<String> = ["presented", "presentFailed", "redirect", "userCancel", "cancel", "lateEvent"]

  private let harness: FlowHarness
  private let invariants: Bool
  private let allowedCodes: Set<String>
  private let model: FlowModel?
  private var calls = 0
  private var attempt = 0
  private var attemptKind = FlowKind.authorize
  private var attemptPolicy = IssuerPolicy.none
  private var runnerIgnored = 0
  private var attemptState: String { "state-\(attempt)" }
  // The accepted launch before the current one, for results addressed to it (`launch: previous`).
  private var previousKind: FlowKind?
  private var previousPolicy = IssuerPolicy.none

  // Process deaths and reloads so far, and the first one each launch delivered a result in.
  private(set) var resets = 0
  private var deliveredIn: [Int: Int] = [:]
  private(set) var heldDiscoveryCount = 0

  /// The launch a session result was produced for: its attempt number, flow kind and issuer policy.
  private struct Launch {
    let attempt: Int
    let kind: FlowKind
    let policy: IssuerPolicy
    var state: String { "state-\(attempt)" }
  }

  private var settledProbe: Probe?
  private var startProbes: [Probe] = []
  private var secondStart: Probe?
  private var resumes: [Probe] = []
  private var cancelReturned: [Bool] = []

  // Probes created since the last process death or reload; earlier promises died with them.
  private var liveProbes: [Probe] = []

  var hasPreviousLaunch: Bool { previousKind != nil }

  init(_ harness: FlowHarness, invariants: Bool = false, allowedCodes: Set<String> = []) {
    self.harness = harness
    self.invariants = invariants
    self.allowedCodes = allowedCodes
    model = invariants ? FlowModel() : nil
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
    let probesBefore = liveProbes
    let settlementsBefore = liveProbes.map(\.settlements)
    let exchangesBefore = harness.exchanges.count
    // The redirect this event handed to the system, as the parameters and launch it was made from.
    var handed: (params: [String: String], launch: Launch)?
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
      handed = (event.params, launch)
    case "lateEvent":
      deliver(redirectOutcome(["state": "match"], current), current)
      handed = (["state": "match"], current)
    case "userCancel":
      deliver(.userCancelled(message: "User cancelled flow"), try launch(event, index))
    case "appReturned":
      if harness.appReturned(Delivery(launchState: current.state, kind: current.kind, outcome: .userCancelled(message: "No redirect"))) {
        if deliveredIn[current.attempt] == nil { deliveredIn[current.attempt] = resets }
      }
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
      harness.processDeath()
      forgetPromises()
    case "reload":
      harness.reload()
      forgetPromises()
    case "discovered":
      try require(heldDiscoveryCount > 0, "discovered@\(index) with no discovery held")
      heldDiscoveryCount -= 1
      harness.discovered()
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
    let at = "\(event.name)@\(index)"
    let reset = event.name == "processDeath" || event.name == "reload"
    let newExchanges = harness.exchanges.count - exchangesBefore
    // Promises that settled during this event, the new ones included.
    let settledNow =
      reset
      ? [] : liveProbes.enumerated().filter { i, probe in probe.settlements > (i < settlementsBefore.count ? settlementsBefore[i] : 0) }.map(\.element)
    try require(liveProbes.allSatisfy { $0.settlements <= 1 }, "I1: a promise settled twice after \(at): \(liveProbes)")
    let codes = Dictionary(grouping: harness.exchanges, by: \.code).mapValues(\.count)
    try require(codes.values.allSatisfy { $0 <= 1 }, "I2: a code was exchanged twice after \(at): \(codes)")
    if (event.name == "start" || event.name == "startAgain") && before.isLive {
      // I3: a second flow is refused and the first one is left alone.
      let refused = liveProbes.last!
      try require(refused.code == FlowModel.inProgress && refused.settlements == 1, "I3: \(at) while \(before) gave \(refused)")
      try require(harness.state == before && newExchanges == 0, "I3: \(at) moved the flow in flight from \(before) to \(harness.state)")
      try require(probesBefore.map(\.settlements) == settlementsBefore, "I3: \(at) settled the flow in flight")
    }
    if let (params, delivered) = handed {
      let iss = params["iss"]
      if (params["state"] ?? "match") != "match" {
        try require(newExchanges == 0, "I4: \(at) with state=\(params["state"]!) started an exchange")
        try require(
          settledNow.allSatisfy { $0.code == FlowModel.authenticationError || $0.code == FlowModel.endSessionFailed },
          "I4: \(at) with state=\(params["state"]!) settled \(settledNow)")
      } else if let error = params["error"] {
        // I4: an error parameter never reaches the exchange, and maps to its OAuth code only once the
        // state and, for authorize, the issuer (I8) pass.
        let issuerFails =
          delivered.kind == .authorize
          && ((iss == "mismatch" && delivered.policy.expectedIssuer != nil)
            || ((iss == nil || iss == "absent") && delivered.policy.required))
        let expected = issuerFails ? FlowModel.authenticationError : error
        try require(newExchanges == 0, "I4: \(at) with error=\(error) started an exchange")
        try require(settledNow.allSatisfy { $0.code == expected }, "I4: \(at) with error=\(error) settled \(settledNow)")
      } else if delivered.kind != .authorize {
      } else if iss == "mismatch" && delivered.policy.expectedIssuer != nil {
        try require(newExchanges == 0, "I8: \(at) with iss=mismatch started an exchange")
        try require(settledNow.allSatisfy { $0.code == FlowModel.authenticationError }, "I8: \(at) with iss=mismatch settled \(settledNow)")
      } else if (iss == nil || iss == "absent") && delivered.policy.required {
        try require(newExchanges == 0, "I8: \(at) without the required iss started an exchange")
        try require(
          settledNow.allSatisfy { $0.code == FlowModel.authenticationError }, "I8: \(at) without the required iss settled \(settledNow)")
      }
    }
    // I6: every exchange used the options of the call whose flow it completes.
    try require(
      harness.exchanges.allSatisfy { $0.expected != nil && $0.used == $0.expected }, "I6: after \(at) an exchange used another call's options")
    for probe in settledNow {
      guard let code = probe.code else { continue }
      try require(allowedCodes.contains(code), "Codes: \(at) settled \(probe.label) with \(code), which is not a code of this platform")
    }
    if before == .settled && Self.afterSettled.contains(event.name) {
      // I5: nothing changes once the flow has settled.
      try require(harness.state == .settled, "I5: \(at) moved a settled flow to \(harness.state)")
      try require(newExchanges == 0, "I5: \(at) started an exchange")
      try require(liveProbes.prefix(settlementsBefore.count).map(\.settlements) == settlementsBefore, "I5: \(at) settled a promise")
      try require(harness.ignored + runnerIgnored > ignoredBefore, "I5: \(at) was not ignored")
    }
    if let model { try compare(model, event, index) }
  }

  private func compare(_ model: FlowModel, _ event: FlowEvent, _ index: Int) throws {
    try model.step(event, index)
    let at = "\(event.name)@\(index)"
    try require(harness.state == model.state, "Model: after \(at) the state is \(harness.state), the model says \(model.state)")
    try require(
      harness.exchanges.map(\.code) == model.exchanges,
      "Model: after \(at) the exchanges are \(harness.exchanges.map(\.code)), the model says \(model.exchanges)")
    try require(
      liveProbes.map(\.description) == model.probes.map(\.description),
      "Model: after \(at) the promises are \(liveProbes), the model says \(model.probes)")
    try require(
      cancelReturned == model.cancelReturned, "Model: after \(at) cancel returned \(cancelReturned), the model says \(model.cancelReturned)")
    try require(
      harness.ignored + runnerIgnored == model.ignored,
      "Model: after \(at) \(harness.ignored + runnerIgnored) events were ignored, the model says \(model.ignored)")
  }

  private func forgetPromises() {
    resets += 1
    heldDiscoveryCount = 0
    liveProbes.removeAll()
    startProbes.removeAll()
    settledProbe = nil
  }

  private func start(_ event: FlowEvent, _ label: String) -> Probe {
    let kind: FlowKind = event.params["flow"] == "logout" ? .logout : .authorize
    let skip = event.params["skipCodeExchange"] == "true"
    let policy = IssuerPolicy(expectedIssuer: Self.expectedIssuer, required: event.params["issRequired"] == "true")
    let discovery = DiscoveryPlan(pending: event.params["discoveryPending"] == "true", fails: event.params["discovery"] == "error")
    let probe = Probe(label)
    liveProbes.append(probe)
    calls += 1
    harness.start(kind: kind, skipCodeExchange: skip, policy: policy, options: .forCall(calls), probe: probe, discovery: discovery)
    if probe.code != FlowModel.inProgress {
      // Accepted: the session this flow opens belongs to a new attempt with its own code.
      if attempt > 0 {
        previousKind = attemptKind
        previousPolicy = attemptPolicy
      }
      attempt += 1
      attemptKind = kind
      attemptPolicy = policy
      if discovery.pending { heldDiscoveryCount += 1 }
    }
    return probe
  }

  private var current: Launch { Launch(attempt: attempt, kind: attemptKind, policy: attemptPolicy) }

  private func launch(_ event: FlowEvent, _ index: Int) throws -> Launch {
    guard event.params["launch"] == "previous" else { return current }
    guard let kind = previousKind else {
      throw FixtureError("\(event.name)@\(index) names a previous launch, but fewer than two were accepted")
    }
    return Launch(attempt: attempt - 1, kind: kind, policy: previousPolicy)
  }

  /// Whether the launch a result would be produced for may still deliver one: a launch's session
  /// delivers into one process or module, so after that one died or reloaded it sends nothing more.
  func canDeliver(previous: Bool) -> Bool {
    guard let first = deliveredIn[previous ? attempt - 1 : attempt] else { return true }
    return first == resets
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
    if deliveredIn[launch.attempt] == nil { deliveredIn[launch.attempt] = resets }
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

  /// A random sequence of `minEvents`...`maxEvents` events, generated one event at a time against
  /// the running harness. With probability `usefulOdds` the next event is one that moves the
  /// current state on; otherwise any event. `exchange` comes only while an exchange is in flight,
  /// `discovered` only while a discovery is held, at most `maxResets` process deaths and reloads,
  /// and a session result only for a launch that has not yet delivered into an earlier process.
  static func runRandom(
    _ harness: FlowHarness, _ random: inout SeededRandom, minEvents: Int, maxEvents: Int, allowedCodes: Set<String>, reach: Reach
  ) throws -> [FlowEvent] {
    let runner = FlowSequenceRunner(harness, invariants: true, allowedCodes: allowedCodes)
    var events: [FlowEvent] = []
    let length = Int.random(in: minEvents...maxEvents, using: &random)
    do {
      while events.count < length {
        let event = randomEvent(&random, harness, runner)
        events.append(event)
        let before = harness.state
        try runner.step(event, events.count - 1)
        reach.record(event, before, harness.state, runner)
      }
      try runner.checkEnd()
    } catch {
      throw FixtureError("\(error)\nEvents: \(events)")
    }
    reach.sequences += 1
    return events
  }

  private static func randomEvent(_ random: inout SeededRandom, _ harness: FlowHarness, _ runner: FlowSequenceRunner) -> FlowEvent {
    let state = harness.state
    if harness.hasPendingExchange && state == .exchanging && Int.random(in: 0..<3, using: &random) > 0 {
      return Bool.random(using: &random)
        ? FlowEvent(name: "exchange", params: ["result": "ok"])
        : FlowEvent(name: "exchange", params: ["result": "error", "code": "invalid_grant"])
    }
    if state == .launching && runner.heldDiscoveryCount > 0 && Bool.random(using: &random) { return FlowEvent(name: "discovered") }
    while true {
      let names = Double.random(in: 0..<1, using: &random) < usefulOdds ? useful[state]! : pickable
      if let event = eventNamed(names.randomElement(using: &random)!, &random, runner) { return event }
    }
  }

  // Nil when the event cannot come now; the caller picks again.
  private static func eventNamed(_ name: String, _ random: inout SeededRandom, _ runner: FlowSequenceRunner) -> FlowEvent? {
    switch name {
    case "start", "startAgain":
      var params = [
        "flow": Int.random(in: 0..<4, using: &random) == 0 ? "logout" : "authorize",
        "skipCodeExchange": String(Int.random(in: 0..<4, using: &random) == 0),
        "issRequired": String(Bool.random(using: &random)),
      ]
      if Double.random(in: 0..<1, using: &random) < 0.15 { params["discoveryPending"] = "true" }
      if Double.random(in: 0..<1, using: &random) < 0.1 { params["discovery"] = "error" }
      return FlowEvent(name: name, params: params)
    case "presentFailed":
      return FlowEvent(name: name, params: ["reason": ["browserNotFound", "sessionStartFailed"].randomElement(using: &random)!])
    case "processDeath", "reload":
      return runner.resets < maxResets ? FlowEvent(name: name) : nil
    case "discovered":
      return runner.heldDiscoveryCount > 0 ? FlowEvent(name: name) : nil
    case "lateEvent":
      return runner.canDeliver(previous: false) ? FlowEvent(name: name) : nil
    case "goodRedirect":
      // A redirect the current launch would accept.
      return runner.canDeliver(previous: false) ? FlowEvent(name: "redirect", params: ["state": "match", "iss": "match"]) : nil
    case "redirect", "userCancel":
      let previous = runner.hasPreviousLaunch && Double.random(in: 0..<1, using: &random) < 0.15
      guard runner.canDeliver(previous: previous) else { return nil }
      var params: [String: String] = [:]
      if previous { params["launch"] = "previous" }
      if name == "redirect" {
        params["state"] = ["match", "match", "match", "match", "mismatch", "absent"].randomElement(using: &random)!
        params["iss"] = ["match", "match", "match", "mismatch", "absent", "absent"].randomElement(using: &random)!
        if Int.random(in: 0..<6, using: &random) == 0 { params["error"] = "access_denied" }
      }
      return FlowEvent(name: name, params: params)
    default:
      return FlowEvent(name: name)
    }
  }

  private static let usefulOdds = 0.6
  private static let maxResets = 3

  /// Events a random sequence draws from: the fixture's vocabulary without `resultCode`, which is
  /// Android's, and `exchange`, which comes only while an exchange is in flight.
  static let pickable = [
    "start", "start", "startAgain", "presented", "presented", "presentFailed", "redirect", "redirect",
    "userCancel", "cancel", "processDeath", "reload", "resume", "resume", "concurrentRefresh", "lateEvent", "discovered",
    "appReturned",
  ]

  // Events that move each state on, or probe what it must refuse.
  private static let useful: [FlowState: [String]] = [
    .idle: ["start", "start", "resume", "redirect"],
    .launching: ["presented", "presented", "presented", "presented", "presented", "presentFailed", "cancel", "startAgain", "reload"],
    .awaitingRedirect: [
      "goodRedirect", "goodRedirect", "goodRedirect", "redirect", "redirect", "userCancel", "appReturned", "cancel", "processDeath", "reload",
      "startAgain",
    ],
    .validating: ["redirect"],
    .exchanging: ["startAgain", "processDeath", "reload", "redirect", "resume"],
    .settled: ["start", "redirect", "lateEvent", "resume", "cancel"],
  ]
}

/// How often the random run reached each state, each event and a few rare situations.
final class Reach: CustomStringConvertible {
  var sequences = 0
  private(set) var states: [String: Int] = [:]
  private(set) var events: [String: Int] = [:]
  private(set) var situations: [String: Int] = [:]

  @MainActor
  func record(_ event: FlowEvent, _ before: FlowState, _ after: FlowState, _ runner: FlowSequenceRunner) {
    states[after.rawValue, default: 0] += 1
    events[event.name, default: 0] += 1
    func saw(_ what: String) { situations[what, default: 0] += 1 }
    if event.params["launch"] == "previous" { saw("previousLaunch") }
    if (event.name == "processDeath" || event.name == "reload") && runner.resets == 2 { saw("secondReset") }
    if event.params["discoveryPending"] == "true" && after != .idle { saw("discoveryPending") }
    if (event.name == "start" || event.name == "startAgain") && before.isLive { saw("refusedStart") }
    if before != .exchanging && after == .exchanging { saw("exchangeStarted") }
  }

  var description: String {
    func sorted(_ counts: [String: Int]) -> String { "{" + counts.sorted { $0.key < $1.key }.map { "\($0.key)=\($0.value)" }.joined(separator: ", ") + "}" }
    return "sequences=\(sequences) states=\(sorted(states)) events=\(sorted(events)) situations=\(sorted(situations))"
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
