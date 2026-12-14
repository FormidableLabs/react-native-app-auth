import Foundation

/// States of an interactive flow, as named in test-fixtures/flow-sequences.json. iOS has no
/// `orphaned` state: nothing survives the process, so no result ever waits to be claimed.
enum FlowState: String, CaseIterable {
  case idle
  case launching
  case awaitingRedirect
  case validating
  case exchanging
  case settled
}

enum FlowKind {
  case authorize
  case logout
}

/// The JS error codes the core rejects with, as listed in test-fixtures/result-shapes.json.
enum ErrorCode {
  static let inProgress = "authentication_in_progress"
  static let userCancelled = "user_cancelled"
  static let flowCancelled = "flow_cancelled"
  static let browserNotFound = "browser_not_found"
  static let authenticationError = "authentication_error"
  static let authenticationFailed = "authentication_failed"
  static let endSessionFailed = "end_session_failed"
  static let configurationError = "configuration_error"
}

/// A promise rejection: `code` is the JS error code, `nativeError` the message of the native cause
/// that JS exposes as `error.nativeError`.
struct Failure: Error, Equatable {
  let code: String
  let message: String?
  let nativeError: String?

  init(code: String, message: String?, nativeError: String? = nil) {
    self.code = code
    self.message = message
    self.nativeError = nativeError
  }
}

/// How a call ends: resolved with a value or rejected with a `Failure`.
enum Settlement {
  case success(Any?)
  case rejected(Failure)
}

/// What the RFC 9207 issuer check expects. `required` is true when discovery advertised
/// `authorization_response_iss_parameter_supported`; `expectedIssuer` is the discovered issuer.
/// Endpoints the app passed get `none`: the check needs a discovered issuer.
struct IssuerPolicy: Equatable {
  let expectedIssuer: String?
  let required: Bool

  static let none = IssuerPolicy(expectedIssuer: nil, required: false)
}

/// An error the provider or the session reported. `code` is the OAuth error or a code of ours; nil
/// takes the flow's fallback code.
struct RedirectError {
  let code: String?
  let message: String?
  let nativeError: String?

  init(code: String?, message: String?, nativeError: String? = nil) {
    self.code = code
    self.message = message
    self.nativeError = nativeError
  }
}

/// A redirect back from the provider. `error` is its error parameter, which counts only after the
/// state check and the issuer check. `state` is the redirect's `state`, which the flow compares
/// with the state it sent (I4).
/// `result` is the mapped result for skipCodeExchange and logout; `response` is the platform's
/// parsed response, which the code exchange uses.
struct Redirect {
  let error: RedirectError?
  let state: String?
  let iss: String?
  let result: Any?
  let response: Any?

  init(error: RedirectError?, state: String?, iss: String?, result: Any?, response: Any? = nil) {
    self.error = error
    self.state = state
    self.iss = iss
    self.result = result
    self.response = response
  }
}

/// A result of the browser step, classified before it reaches the coordinator.
enum RedirectOutcome {
  case redirect(Redirect)
  /// The session failed without a redirect.
  case failed(RedirectError)
  /// The person closed the sheet, or declined the system sign-in alert.
  case userCancelled(message: String?)
}

/// One result of a launch. `launchState` is the `state` of the launch the result was produced for;
/// a live flow takes only a delivery addressed to its own launch. Each session reports once,
/// so unlike Android there is no delivery token to recognise a result forwarded twice: a second
/// result finds its flow no longer waiting and is ignored.
struct Delivery {
  let launchState: String?
  let kind: FlowKind
  let outcome: RedirectOutcome
}

/// Why a flow could not open its session.
enum LaunchFailure {
  case browserNotFound(message: String?)
  case startFailed(message: String?)
  /// A failure with its own code, such as a discovery error before the launch.
  case rejected(Failure)
}

/// Work the coordinator asks its owner to do once an event is handled.
enum FlowCommand<C> {
  /// Resolve the configuration and open the session for the flow.
  case launch(Flow<C>)
  /// Exchange the code in the delivery with the options the flow captured.
  case exchange(Flow<C>, Delivery)
  /// Settle the flow's promise. Emitted once per flow.
  case settle(Flow<C>, Settlement)
}

/// One interactive flow. `context` is the owner's per-call data (its promise and the options it
/// captured at start); the coordinator never reads it.
final class Flow<C> {
  let id: Int
  let kind: FlowKind
  let skipCodeExchange: Bool
  let context: C

  /// Set by the owner before the session opens, once the configuration is known.
  var issuerPolicy: IssuerPolicy?

  /// The `state` of the request this flow sent, set when its session is about to open (I4).
  /// Session results name their launch by it, and a redirect must carry it.
  var expectedState: String?

  var state: FlowState = .launching

  init(id: Int, kind: FlowKind, skipCodeExchange: Bool, context: C) {
    self.id = id
    self.kind = kind
    self.skipCodeExchange = skipCodeExchange
    self.context = context
  }
}

enum StartResult<C> {
  case started(Flow<C>, [FlowCommand<C>])
  case rejected(Failure)
}

/// `state` is the `state` of the cancelled flow's launch, when it had one: the session to close.
struct CancelResult<C> {
  let cancelled: Bool
  let commands: [FlowCommand<C>]
  let state: String?
}
