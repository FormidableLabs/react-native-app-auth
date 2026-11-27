import Foundation
@testable import RNAppAuthCore

/// Records how a promise settled. Settling twice is recorded, not prevented: I1 is checked on it.
final class Probe: CustomStringConvertible {
  let label: String
  private(set) var settlements = 0
  private(set) var value: Any?
  private(set) var code: String?
  private(set) var failure: Failure?

  init(_ label: String) { self.label = label }

  func resolve(_ result: Any?) {
    settlements += 1
    value = result
  }

  func reject(_ failure: Failure) {
    settlements += 1
    code = failure.code
    self.failure = failure
  }

  func settle(_ settlement: Settlement) {
    switch settlement {
    case .success(let value): resolve(value)
    case .rejected(let failure): reject(failure)
    }
  }

  /// `pending`, `null`, `result` or `error:<code>`, as the fixture's resume outcomes are written.
  var outcome: String {
    if settlements == 0 { return "pending" }
    if let code { return "error:\(code)" }
    return value == nil ? "null" : "result"
  }

  var description: String { "\(label)(\(outcome), \(settlements))" }
}

/// Per-call options a flow captures at start: headers and timeout. Each call gets distinct values,
/// so a mix-up shows (I6). iOS has no insecure mode or client authentication method to capture:
/// ATS decides about http, and AppAuth authenticates the client itself.
struct CallOptions: Equatable {
  let headers: [String: String]
  let timeoutSeconds: Double

  static func forCall(_ call: Int) -> CallOptions {
    CallOptions(headers: ["X-Call": "call-\(call)"], timeoutSeconds: Double(call))
  }
}

/// One token exchange the system under test ran, with the options it used and the ones expected:
/// those of the launch its delivery is addressed to. Nil when the harness never saw that launch.
struct ExchangeRecord {
  let code: String
  let used: CallOptions
  let expected: CallOptions?
}

/// How a start's discovery goes: `pending` holds it until `discovered`, `fails` makes it fail.
struct DiscoveryPlan {
  var pending = false
  var fails = false
}

/// The rejection a failed discovery gives the flow waiting for it.
let discoveryFailure = Failure(code: "service_configuration_fetch_error", message: "Failed to fetch configuration")

/// The system under test as the fixture runner drives it. Two bindings exist: the bare coordinator
/// with fake command sinks (`CoordinatorHarness`) and the module core over a fake platform
/// (`CoreHarness`).
@MainActor
protocol FlowHarness: AnyObject {
  var state: FlowState { get }
  var ignored: Int { get }
  var exchanges: [ExchangeRecord] { get }
  var hasPendingExchange: Bool { get }

  func start(kind: FlowKind, skipCodeExchange: Bool, policy: IssuerPolicy, options: CallOptions, probe: Probe, discovery: DiscoveryPlan)

  /// The oldest discovery that a start held finishes, with the result its plan named.
  func discovered()

  /// The session of the last launch opened, for a request whose `state` is `state`. Returns false
  /// when no launch was requested in this process, or the flow no longer wanted it.
  func presented(state: String) -> Bool

  func presentFailed(_ failure: LaunchFailure) -> Bool

  /// A session result. Returns false when no launch in this process could have produced it.
  func deliver(_ delivery: Delivery) -> Bool

  /// The person comes back to the app from the browser. `abandoned` is the result the current
  /// launch's browser step ends with when no redirect came. Returns true when it was delivered.
  func appReturned(_ abandoned: Delivery) -> Bool

  func cancel() -> Bool

  func finishExchange(_ settlement: Settlement)

  func resume(probe: Probe)

  func concurrentRefresh(options: CallOptions, probe: Probe)

  /// Everything in memory is gone: a new coordinator, and no session survives.
  func processDeath()

  /// A JS reload: the module goes away and a new one starts. On iOS nothing survives it either.
  func reload()
}

/// The coordinator alone; its commands go to fake sinks that record launches and exchanges.
@MainActor
final class CoordinatorHarness: FlowHarness {
  struct Call {
    let probe: Probe
    let options: CallOptions
  }

  private var coordinator = FlowCoordinator<Call>()
  private var ignoredBefore = 0
  private var pendingLaunch: Flow<Call>?
  private var heldDiscoveries: [(flow: Flow<Call>, fails: Bool)] = []
  private var pendingExchange: Flow<Call>?
  private var launchOptions: [String: CallOptions] = [:]
  private(set) var exchanges: [ExchangeRecord] = []

  var state: FlowState { coordinator.state }
  var ignored: Int { ignoredBefore + coordinator.ignoredEvents }
  var hasPendingExchange: Bool { pendingExchange != nil }

  func start(kind: FlowKind, skipCodeExchange: Bool, policy: IssuerPolicy, options: CallOptions, probe: Probe, discovery: DiscoveryPlan) {
    switch coordinator.start(kind: kind, skipCodeExchange: skipCodeExchange, context: Call(probe: probe, options: options)) {
    case .rejected(let failure):
      probe.reject(failure)
    case .started(let flow, let commands):
      flow.issuerPolicy = policy
      // As the core does: the launch waits for discovery, which may fail instead.
      if discovery.pending {
        heldDiscoveries.append((flow, discovery.fails))
      } else if discovery.fails {
        run(coordinator.launchFailed(flow, failure: .rejected(discoveryFailure)))
      } else {
        run(commands)
      }
    }
  }

  func discovered() {
    let (flow, fails) = heldDiscoveries.removeFirst()
    if fails {
      run(coordinator.launchFailed(flow, failure: .rejected(discoveryFailure)))
    } else if coordinator.isLaunching(flow) {
      pendingLaunch = flow
    }
  }

  func presented(state: String) -> Bool {
    guard let flow = pendingLaunch else { return false }
    _ = coordinator.prepareLaunch(flow, expectedState: state)
    launchOptions[state] = flow.context.options
    run(coordinator.presented(flow))
    return true
  }

  func presentFailed(_ failure: LaunchFailure) -> Bool {
    guard let flow = pendingLaunch else { return false }
    run(coordinator.launchFailed(flow, failure: failure))
    return true
  }

  func deliver(_ delivery: Delivery) -> Bool {
    run(coordinator.deliver(delivery))
    return true
  }

  // The coordinator has no such event: the platform ends the browser step while the flow waits.
  func appReturned(_ abandoned: Delivery) -> Bool {
    guard coordinator.state == .awaitingRedirect else { return false }
    return deliver(abandoned)
  }

  func cancel() -> Bool {
    let result = coordinator.cancel()
    run(result.commands)
    return result.cancelled
  }

  func finishExchange(_ settlement: Settlement) {
    guard let flow = pendingExchange else { preconditionFailure("No exchange in flight") }
    pendingExchange = nil
    run(coordinator.exchangeFinished(flow, settlement: settlement))
  }

  func resume(probe: Probe) {
    probe.settle(coordinator.resume())
  }

  // A refresh never touches the coordinator; at this level there is nothing it could change.
  func concurrentRefresh(options: CallOptions, probe: Probe) {
    probe.resolve("refreshed")
  }

  func processDeath() {
    ignoredBefore += coordinator.ignoredEvents
    coordinator = FlowCoordinator()
    pendingLaunch = nil
    pendingExchange = nil
    heldDiscoveries.removeAll()
    launchOptions.removeAll()
  }

  func reload() {
    processDeath()
  }

  private func run(_ commands: [FlowCommand<Call>]) {
    for command in commands {
      switch command {
      case .launch(let flow):
        pendingLaunch = flow
      case .exchange(let flow, let delivery):
        let expected = delivery.launchState.flatMap { launchOptions[$0] }
        exchanges.append(ExchangeRecord(code: exchangedCode(delivery), used: flow.context.options, expected: expected))
        pendingExchange = flow
      case .settle(let flow, let settlement):
        flow.context.probe.settle(settlement)
      }
    }
  }
}

/// The code a runner-made delivery carries as its response.
func exchangedCode(_ delivery: Delivery) -> String {
  guard case .redirect(let redirect) = delivery.outcome, let code = redirect.response as? String else {
    preconditionFailure("An exchange started for a delivery without a code: \(delivery)")
  }
  return code
}
