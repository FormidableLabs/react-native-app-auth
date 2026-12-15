import Foundation

/// The state machine for the interactive flows (authorize and logout), as specified by
/// test-fixtures/flow-sequences.json and its invariants I1–I8. The same machine as the Android
/// coordinator, without its recovery: on iOS nothing outlives the process, so there is no orphaned
/// state and `resume` never claims anything.
///
/// One flow at a time: authorize and logout share the slot (I3). Each event method changes state
/// and returns the commands its owner must run. A `.settle` command is emitted at most once per
/// flow, which is what makes every promise settle exactly once (I1) whatever order events arrive in.
///
/// Thread confinement: main actor only, like everything that calls it.
@MainActor
final class FlowCoordinator<C> {
  private var current: Flow<C>?
  private var nextId = 1

  /// Events ignored because of the state they arrived in (I5). For tests and diagnostics.
  private(set) var ignoredEvents = 0

  var state: FlowState {
    current?.state ?? .idle
  }

  /// The live flow, if any.
  var liveFlow: Flow<C>? {
    guard let flow = current, flow.state != .settled else { return nil }
    return flow
  }

  /// Starts an interactive flow, or rejects with `authentication_in_progress` while another one is
  /// live.
  func start(kind: FlowKind, skipCodeExchange: Bool, context: C) -> StartResult<C> {
    if liveFlow != nil {
      return .rejected(Failure(code: ErrorCode.inProgress, message: "Another authorization or logout is already in progress"))
    }
    let flow = Flow(id: nextId, kind: kind, skipCodeExchange: skipCodeExchange && kind == .authorize, context: context)
    nextId += 1
    current = flow
    return .started(flow, [.launch(flow)])
  }

  /// Whether `flow` is still waiting for its session to open. Checked right before the launch.
  func isLaunching(_ flow: Flow<C>) -> Bool {
    flow === current && flow.state == .launching
  }

  /// Right before `flow`'s session opens: records the `state` its request carries and says whether
  /// the flow still wants the session. A flow that was cancelled meanwhile keeps no state.
  func prepareLaunch(_ flow: Flow<C>, expectedState: String?) -> Bool {
    guard isLaunching(flow) else { return false }
    flow.expectedState = expectedState
    return true
  }

  /// The session for `flow` is now showing.
  func presented(_ flow: Flow<C>) -> [FlowCommand<C>] {
    guard isLaunching(flow) else {
      ignoredEvents += 1
      return []
    }
    flow.state = .awaitingRedirect
    return []
  }

  /// `flow` could not open its session (or could not get as far as trying).
  func launchFailed(_ flow: Flow<C>, failure: LaunchFailure) -> [FlowCommand<C>] {
    guard isLaunching(flow) else {
      ignoredEvents += 1
      return []
    }
    let rejection: Failure
    switch failure {
    case .browserNotFound(let message):
      rejection = Failure(code: ErrorCode.browserNotFound, message: message)
    case .startFailed(let message):
      rejection = Failure(code: launchFailureCode(flow), message: message)
    case .rejected(let failure):
      rejection = failure
    }
    return settle(flow, .rejected(rejection))
  }

  /// A session result arrived. The live flow waiting for it takes it if it was produced for that
  /// flow's launch; anything else (a duplicate, a late result, one for an earlier launch, or
  /// one for the other flow kind) is ignored.
  func deliver(_ delivery: Delivery) -> [FlowCommand<C>] {
    guard let flow = current, flow.state == .awaitingRedirect, flow.kind == delivery.kind,
      addressed(flow, by: delivery)
    else {
      ignoredEvents += 1
      return []
    }
    return validate(flow, delivery)
  }

  /// The code exchange that `flow` started finished.
  func exchangeFinished(_ flow: Flow<C>, settlement: Settlement) -> [FlowCommand<C>] {
    guard flow === current, flow.state == .exchanging else {
      ignoredEvents += 1
      return []
    }
    return settle(flow, settlement)
  }

  /// Programmatic cancel. Settles a flow that is launching or waiting for its redirect with
  /// `flow_cancelled`; a result that follows is ignored (I8). A flow that is exchanging its code is
  /// left to finish, because the code has already been sent.
  func cancel() -> CancelResult<C> {
    guard let flow = current, flow.state == .launching || flow.state == .awaitingRedirect else {
      ignoredEvents += 1
      return CancelResult(cancelled: false, commands: [], state: nil)
    }
    let state = flow.expectedState
    let commands = settle(flow, .rejected(Failure(code: ErrorCode.flowCancelled, message: "The flow was cancelled")))
    return CancelResult(cancelled: true, commands: commands, state: state)
  }

  /// `resumePendingAuthorize()`. Nothing survives a process death on iOS, so there is never a
  /// result to claim: it resolves null and changes nothing (I7). Only the core's
  /// `resumePendingAuthorize` calls it, for the shared flow fixture.
  func resume() -> Settlement {
    .success(nil)
  }

  private func validate(_ flow: Flow<C>, _ delivery: Delivery) -> [FlowCommand<C>] {
    flow.state = .validating
    let failure: Failure?
    var result: Any?
    switch delivery.outcome {
    case .userCancelled(let message):
      failure = Failure(code: ErrorCode.userCancelled, message: message)
    case .failed(let error):
      failure = self.failure(error, flow)
    case .redirect(let redirect):
      result = redirect.result
      // I4 against the request this flow sent, then the issuer (RFC 9207 section 2.4): a provider
      // error counts only from a response that passed both.
      if redirect.state != flow.expectedState {
        failure = Failure(code: redirectFailureCode(flow), message: "The state in the response does not match the request")
      } else if flow.kind == .authorize, let issuer = issuerFailure(flow, redirect) {
        failure = issuer
      } else if let error = redirect.error {
        failure = self.failure(error, flow)
      } else {
        failure = nil
      }
    }
    if let failure {
      return settle(flow, .rejected(failure))
    }
    if flow.kind == .logout || flow.skipCodeExchange {
      return settle(flow, .success(result))
    }
    flow.state = .exchanging
    return [.exchange(flow, delivery)]
  }

  // RFC 9207: a required iss must be present, and a present iss must name the expected issuer.
  private func issuerFailure(_ flow: Flow<C>, _ redirect: Redirect) -> Failure? {
    let policy = flow.issuerPolicy ?? .none
    if redirect.iss == nil && policy.required {
      return Failure(
        code: ErrorCode.authenticationError,
        message: "The authorization response has no iss parameter, which the issuer requires")
    }
    if let iss = redirect.iss, let expected = policy.expectedIssuer, iss != expected {
      return Failure(code: ErrorCode.authenticationError, message: "The authorization response came from a different issuer")
    }
    return nil
  }

  // A live flow takes only a result of its own launch, so a cancel or redirect that an earlier
  // launch's session reports late cannot settle it.
  private func addressed(_ flow: Flow<C>, by delivery: Delivery) -> Bool {
    guard let expected = flow.expectedState else { return true }
    return delivery.launchState == expected
  }

  private func settle(_ flow: Flow<C>, _ settlement: Settlement) -> [FlowCommand<C>] {
    flow.state = .settled
    return [.settle(flow, settlement)]
  }

  private func redirectFailureCode(_ flow: Flow<C>) -> String {
    flow.kind == .authorize ? ErrorCode.authenticationError : ErrorCode.endSessionFailed
  }

  private func launchFailureCode(_ flow: Flow<C>) -> String {
    flow.kind == .authorize ? ErrorCode.authenticationFailed : ErrorCode.endSessionFailed
  }

  private func failure(_ error: RedirectError, _ flow: Flow<C>) -> Failure {
    Failure(code: error.code ?? redirectFailureCode(flow), message: error.message ?? error.code, nativeError: error.nativeError)
  }
}
