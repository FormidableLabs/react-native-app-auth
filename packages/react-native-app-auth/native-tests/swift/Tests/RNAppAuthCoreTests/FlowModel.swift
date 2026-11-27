import Foundation
@testable import RNAppAuthCore

/// The reference model of the interactive flow on iOS, written from test-fixtures/flow-sequences.json
/// (its event notes and I1–I8), not from FlowCoordinator. It takes the fixture's events and predicts
/// every observable: the state, how each promise settled, the exchanges, the ignored count and the
/// return value of each cancel. The random run checks the system under test against it after every
/// event, and the model must predict every iOS row, which checks the model against the fixture first.
///
/// iOS semantics: nothing outlives a process death or a reload, so there is no orphaned state and
/// `resume` always resolves null. The Android model (FlowModel.kt) adds the stash.
@MainActor
final class FlowModel {
  /// An accepted start: the launch its session belongs to. Attempt 0 stands for "no start yet".
  private final class Attempt {
    let id: Int
    let kind: FlowKind
    let issRequired: Bool
    let hasIssuer: Bool
    var code: String { "code-\(id)" }

    init(_ id: Int, _ kind: FlowKind, issRequired: Bool, hasIssuer: Bool) {
      self.id = id
      self.kind = kind
      self.issRequired = issRequired
      self.hasIssuer = hasIssuer
    }
  }

  private final class ModelFlow {
    let probe: Probe
    let kind: FlowKind
    let skip: Bool
    let attempt: Attempt
    var state = FlowState.launching

    init(_ probe: Probe, _ kind: FlowKind, _ skip: Bool, _ attempt: Attempt) {
      self.probe = probe
      self.kind = kind
      self.skip = skip
      self.attempt = attempt
    }
  }

  private let noStart = Attempt(0, .authorize, issRequired: false, hasIssuer: false)
  private var attempts = 0
  private lazy var current = noStart
  private var previous: Attempt?

  private var flow: ModelFlow?
  // The flow of the last session launch requested in this process, if any.
  private var launched: ModelFlow?
  private var discoveries: [(flow: ModelFlow, fails: Bool)] = []

  private(set) var ignored = 0
  private(set) var exchanges: [String] = []
  private(set) var cancelReturned: [Bool] = []
  private(set) var resumes: [Probe] = []

  /// Promises created since the last process death or reload, in order.
  private(set) var probes: [Probe] = []
  private(set) var startProbes: [Probe] = []
  private(set) var secondStart: Probe?

  var state: FlowState { flow?.state ?? .idle }

  func step(_ event: FlowEvent, _ index: Int) throws {
    switch event.name {
    case "start": startProbes.append(start(event, Probe("start@\(index)")))
    case "startAgain": secondStart = start(event, Probe("startAgain@\(index)"))
    case "presented": presented()
    case "presentFailed": presentFailed(event.params["reason"])
    case "redirect", "userCancel": deliver(try target(event), event)
    case "appReturned":
      if state == .awaitingRedirect { deliver(current, FlowEvent(name: "userCancel")) }
    case "lateEvent": deliver(current, FlowEvent(name: "redirect", params: ["state": "match"]))
    case "cancel": cancel()
    case "exchange":
      guard let live = flow, live.state == .exchanging else { throw FixtureError("exchange@\(index) with no exchange in flight") }
      settle(live, event.params["result"] == "error" ? (event.params["code"] ?? "invalid_grant") : nil)
    case "processDeath", "reload": reset()
    case "resume":
      // I7: nothing survives on iOS, so there is never a result to claim.
      let probe = Probe("resume@\(index)")
      probes.append(probe)
      resumes.append(probe)
      probe.resolve(nil)
    case "concurrentRefresh":
      let probe = Probe("refresh@\(index)")
      probes.append(probe)
      probe.resolve("refreshed")
    case "discovered": discovered()
    default: throw FixtureError("Unknown event \(event.name)")
    }
  }

  /// What the model predicts for a whole sequence, in the runner's terms, for the fixture's check.
  func result() -> RunResult {
    let options = CallOptions.forCall(0)
    return RunResult(
      settled: startProbes.last,
      earlierSettled: Array(startProbes.dropLast()),
      secondStart: secondStart,
      exchanges: exchanges.map { ExchangeRecord(code: $0, used: options, expected: options) },
      ignored: ignored,
      resumes: resumes,
      cancelReturned: cancelReturned,
      finalState: state)
  }

  private var isLive: Bool { flow.map { $0.state != .settled } ?? false }

  private func start(_ event: FlowEvent, _ probe: Probe) -> Probe {
    probes.append(probe)
    let kind: FlowKind = event.params["flow"] == "logout" ? .logout : .authorize
    if isLive {
      // I3: the flow in flight is left alone.
      probe.reject(Failure(code: Self.inProgress, message: nil))
      return probe
    }
    previous = attempts > 0 ? current : nil
    attempts += 1
    current = Attempt(attempts, kind, issRequired: event.params["issRequired"] == "true", hasIssuer: true)
    let started = ModelFlow(probe, kind, event.params["skipCodeExchange"] == "true" && kind == .authorize, current)
    flow = started
    let fails = event.params["discovery"] == "error"
    if event.params["discoveryPending"] == "true" {
      discoveries.append((started, fails))
    } else if fails {
      settle(started, Self.serviceConfigurationFetchError)
    } else {
      launched = started
    }
    return probe
  }

  private func discovered() {
    let (waiting, fails) = discoveries.removeFirst()
    let stillLaunching = waiting === flow && waiting.state == .launching
    if fails && stillLaunching {
      settle(waiting, Self.serviceConfigurationFetchError)
    } else if fails {
      // The failure reaches a flow that is no longer launching.
      ignored += 1
    } else if stillLaunching {
      launched = waiting
    }
    // A cancelled flow opens no session.
  }

  // The session of the last launch reports; only the flow that is still launching takes it.
  private func presented() {
    guard let launch = launched, launch === flow, launch.state == .launching else {
      ignored += 1
      return
    }
    launch.state = .awaitingRedirect
  }

  private func presentFailed(_ reason: String?) {
    guard let launch = launched, launch === flow, launch.state == .launching else {
      ignored += 1
      return
    }
    if reason == "sessionStartFailed" {
      settle(launch, launch.kind == .logout ? Self.endSessionFailed : Self.authenticationFailed)
    } else {
      settle(launch, Self.browserNotFound)
    }
  }

  private func target(_ event: FlowEvent) throws -> Attempt {
    guard event.params["launch"] == "previous" else { return current }
    guard let previous else { throw FixtureError("\(event.name) names a previous launch, but fewer than two were accepted") }
    return previous
  }

  private func deliver(_ attempt: Attempt, _ event: FlowEvent) {
    guard let live = flow, live.state == .awaitingRedirect, live.attempt === attempt else {
      // A duplicate, a late result, one for another launch, or one with no flow to take it.
      ignored += 1
      return
    }
    validate(live, event)
  }

  private func cancel() {
    if let live = flow, live.state == .launching || live.state == .awaitingRedirect {
      settle(live, Self.flowCancelled)
      cancelReturned.append(true)
    } else {
      ignored += 1
      cancelReturned.append(false)
    }
  }

  // Everything in memory is gone, and with it every session.
  private func reset() {
    flow = nil
    launched = nil
    discoveries.removeAll()
    probes.removeAll()
    startProbes.removeAll()
    secondStart = nil
  }

  private func validate(_ target: ModelFlow, _ event: FlowEvent) {
    let failure: String?
    if event.name == "userCancel" {
      failure = Self.userCancelled
    } else if let error = event.params["error"] {
      // I4: an error parameter wins over the state check.
      failure = error
    } else if (event.params["state"] ?? "match") != "match" {
      failure = target.kind == .authorize ? Self.authenticationError : Self.endSessionFailed
    } else if target.kind == .authorize {
      failure = issuerFailure(target, event.params["iss"])
    } else {
      failure = nil
    }
    if let failure {
      settle(target, failure)
    } else if target.kind == .logout || target.skip {
      settle(target, nil)
    } else {
      target.state = .exchanging
      exchanges.append(target.attempt.code)
    }
  }

  // I8, against the policy of the launch the redirect answers.
  private func issuerFailure(_ target: ModelFlow, _ iss: String?) -> String? {
    if (iss == nil || iss == "absent") && target.attempt.issRequired { return Self.authenticationError }
    if iss == "mismatch" && target.attempt.hasIssuer { return Self.authenticationError }
    return nil
  }

  /// Settles `target`'s promise: rejected with `code`, or resolved when `code` is nil.
  private func settle(_ target: ModelFlow, _ code: String?) {
    target.state = .settled
    if let code { target.probe.reject(Failure(code: code, message: nil)) } else { target.probe.resolve("result") }
  }

  // The codes as test-fixtures/result-shapes.json names them, spelled out so a changed constant in
  // the production code does not change the model with it.
  static let serviceConfigurationFetchError = "service_configuration_fetch_error"
  static let inProgress = "authentication_in_progress"
  static let userCancelled = "user_cancelled"
  static let flowCancelled = "flow_cancelled"
  static let browserNotFound = "browser_not_found"
  static let authenticationError = "authentication_error"
  static let authenticationFailed = "authentication_failed"
  static let endSessionFailed = "end_session_failed"
}
