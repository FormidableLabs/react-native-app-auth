import Foundation

/// States of an interactive flow, as named in test-fixtures/flow-sequences.json. iOS has no
/// `orphaned` state: nothing survives the process, so no result ever waits to be claimed.
public enum FlowState: String, CaseIterable {
  case idle
  case launching
  case awaitingRedirect
  case validating
  case exchanging
  case settled
}

public enum FlowKind {
  case authorize
  case logout
}

/// The JS error codes the core rejects with, as listed in test-fixtures/result-shapes.json.
public enum ErrorCode {
  public static let inProgress = "authentication_in_progress"
  public static let userCancelled = "user_cancelled"
  public static let flowCancelled = "flow_cancelled"
  public static let browserNotFound = "browser_not_found"
  public static let authenticationError = "authentication_error"
  public static let authenticationFailed = "authentication_failed"
  public static let endSessionFailed = "end_session_failed"
  public static let configurationError = "configuration_error"
}

/// A promise rejection: `code` is the JS error code, `nativeError` the message of the native cause
/// that JS exposes as `error.nativeError`.
public struct Failure: Error, Equatable {
  public let code: String
  public let message: String?
  public let nativeError: String?

  public init(code: String, message: String?, nativeError: String? = nil) {
    self.code = code
    self.message = message
    self.nativeError = nativeError
  }
}

/// How a call ends: resolved with a value or rejected with a `Failure`.
public enum Settlement {
  case success(Any?)
  case rejected(Failure)
}

/// What the RFC 9207 issuer check expects. `required` is true when discovery advertised
/// `authorization_response_iss_parameter_supported`; `expectedIssuer` is the discovered issuer.
/// Endpoints the app passed get `none`: the check needs a discovered issuer.
public struct IssuerPolicy: Equatable {
  public let expectedIssuer: String?
  public let required: Bool

  public init(expectedIssuer: String?, required: Bool) {
    self.expectedIssuer = expectedIssuer
    self.required = required
  }

  public static let none = IssuerPolicy(expectedIssuer: nil, required: false)
}

/// An error the provider or the session reported. `code` is the OAuth error or a code of ours; nil
/// takes the flow's fallback code.
public struct RedirectError {
  public let code: String?
  public let message: String?
  public let nativeError: String?

  public init(code: String?, message: String?, nativeError: String? = nil) {
    self.code = code
    self.message = message
    self.nativeError = nativeError
  }
}

/// A redirect back from the provider. `error` is its error parameter, which wins over the state
/// check. `state` is the redirect's `state`, which the flow compares with the state it sent (I4).
/// `result` is the mapped result for skipCodeExchange and logout; `response` is the platform's
/// parsed response, which the code exchange uses.
public struct Redirect {
  public let error: RedirectError?
  public let state: String?
  public let iss: String?
  public let result: Any?
  public let response: Any?

  public init(error: RedirectError?, state: String?, iss: String?, result: Any?, response: Any? = nil) {
    self.error = error
    self.state = state
    self.iss = iss
    self.result = result
    self.response = response
  }
}

/// A result of the browser step, classified before it reaches the coordinator.
public enum RedirectOutcome {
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
public struct Delivery {
  public let launchState: String?
  public let kind: FlowKind
  public let outcome: RedirectOutcome

  public init(launchState: String?, kind: FlowKind, outcome: RedirectOutcome) {
    self.launchState = launchState
    self.kind = kind
    self.outcome = outcome
  }
}

/// Why a flow could not open its session.
public enum LaunchFailure {
  case browserNotFound(message: String?)
  case startFailed(message: String?)
  /// A failure with its own code, such as a discovery error before the launch.
  case rejected(Failure)
}

/// Work the coordinator asks its owner to do once an event is handled.
public enum FlowCommand<C> {
  /// Resolve the configuration and open the session for the flow.
  case launch(Flow<C>)
  /// Exchange the code in the delivery with the options the flow captured.
  case exchange(Flow<C>, Delivery)
  /// Settle the flow's promise. Emitted once per flow.
  case settle(Flow<C>, Settlement)
}

/// One interactive flow. `context` is the owner's per-call data (its promise and the options it
/// captured at start); the coordinator never reads it.
public final class Flow<C> {
  public let id: Int
  public let kind: FlowKind
  public let skipCodeExchange: Bool
  public let context: C

  /// Set by the owner before the session opens, once the configuration is known.
  public var issuerPolicy: IssuerPolicy?

  /// The `state` of the request this flow sent, set when its session is about to open (I4).
  /// Session results name their launch by it, and a redirect must carry it.
  public internal(set) var expectedState: String?

  internal(set) public var state: FlowState = .launching

  init(id: Int, kind: FlowKind, skipCodeExchange: Bool, context: C) {
    self.id = id
    self.kind = kind
    self.skipCodeExchange = skipCodeExchange
    self.context = context
  }
}

public enum StartResult<C> {
  case started(Flow<C>, [FlowCommand<C>])
  case rejected(Failure)
}

/// `state` is the `state` of the cancelled flow's launch, when it had one: the session to close.
public struct CancelResult<C> {
  public let cancelled: Bool
  public let commands: [FlowCommand<C>]
  public let state: String?
}
