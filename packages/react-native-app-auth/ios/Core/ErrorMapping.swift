import Foundation

/// The parts of an `NSError` from AppAuth that decide how it is reported, copied out by the adapter.
public struct ErrorFields: Equatable {
  public var domain: String
  public var code: Int
  /// `localizedDescription`.
  public var description: String?
  /// The OAuth error response (`OIDOAuthErrorResponseErrorKey`): its `error` and `error_description`.
  public var oauthError: String?
  public var oauthErrorDescription: String?
  /// `NSUnderlyingErrorKey`'s `localizedDescription`, which JS exposes as `error.nativeError`.
  public var underlying: String?
  /// `NSUnderlyingErrorKey`'s domain and code: AppAuth wraps every `ASWebAuthenticationSession`
  /// error as a user cancel, and only these tell them apart.
  public var underlyingDomain: String?
  public var underlyingCode: Int?
  /// For a state mismatch, the redirect's own parameters, which AppAuth puts in `userInfo`.
  public var redirectState: String?
  public var redirectIss: String?

  public init(
    domain: String, code: Int, description: String? = nil, oauthError: String? = nil, oauthErrorDescription: String? = nil,
    underlying: String? = nil, redirectState: String? = nil, redirectIss: String? = nil, underlyingDomain: String? = nil,
    underlyingCode: Int? = nil
  ) {
    self.domain = domain
    self.code = code
    self.description = description
    self.oauthError = oauthError
    self.oauthErrorDescription = oauthErrorDescription
    self.underlying = underlying
    self.redirectState = redirectState
    self.redirectIss = redirectIss
    self.underlyingDomain = underlyingDomain
    self.underlyingCode = underlyingCode
  }
}

/// How AppAuth-iOS errors become rejections and session outcomes, per the 10.0 column of
/// test-fixtures/result-shapes.json. The codes and messages are 9.x's, except that a provider's
/// OAuth `error` is passed through whatever its value, as Android does, and a dismissed sheet is
/// `user_cancelled`.
public enum ErrorMapping {
  // AppAuth's domain strings (OIDError.h).
  public static let generalDomain = "org.openid.appauth.general"
  public static let authorizationDomain = "org.openid.appauth.oauth_authorization"
  public static let tokenDomain = "org.openid.appauth.oauth_token"
  public static let registrationDomain = "org.openid.appauth.oauth_registration"
  public static let resourceServerDomain = "org.openid.appauth.resourceserver"
  public static let httpDomain = "org.openid.appauth.remote-http"

  // OIDErrorCode values in the general domain.
  public static let userCanceledAuthorizationFlow = -3
  public static let programCanceledAuthorizationFlow = -4
  public static let safariOpenError = -9
  public static let idTokenFailedValidation = -15

  /// OIDErrorCodeOAuthClientError: in the authorization domain, the state check failed.
  public static let oauthClientError = -0xEFFF

  /// `ASWebAuthenticationSessionErrorDomain`, as a string because the core imports only Foundation.
  /// The adapter asserts in debug builds that the two are equal.
  public static let webAuthenticationSessionDomain = "com.apple.AuthenticationServices.WebAuthenticationSession"
  /// `ASWebAuthenticationSessionError.Code.canceledLogin`: the person closed the sheet. The other
  /// codes (2, 3) mean the sheet could not be shown.
  public static let webAuthenticationSessionCanceledLogin = 1

  public static let serviceConfigurationFetchError = "service_configuration_fetch_error"
  public static let tokenExchangeFailed = "token_exchange_failed"
  public static let tokenRefreshFailed = "token_refresh_failed"
  public static let registrationFailed = "registration_failed"

  static let oauthDomains: Set<String> = [authorizationDomain, tokenDomain, registrationDomain]

  /// A failed network call (code exchange, refresh, registration): the provider's OAuth error when
  /// it sent one, else `fallback`. An ID token that fails AppAuth's checks (nonce, issuer, audience,
  /// expiry, `iat`) is not an OAuth error, so the exchange rejects `token_exchange_failed`.
  public static func failure(_ error: ErrorFields, fallback: String) -> Failure {
    Failure(code: oauthCode(error) ?? fallback, message: message(error), nativeError: error.underlying)
  }

  /// Discovery failed: always `service_configuration_fetch_error`, whatever AppAuth reported.
  public static func discovery(_ error: ErrorFields?) -> Failure {
    Failure(
      code: serviceConfigurationFetchError, message: error.map(message) ?? "Failed to fetch configuration",
      nativeError: error?.underlying)
  }

  /// What a session's error callback means for its flow. The coordinator decides the rest: a
  /// redirect with an error settles with it, and one whose state differs from the request's
  /// settles `authentication_error` (logout: `end_session_failed`).
  public static func sessionOutcome(_ error: ErrorFields, kind: FlowKind) -> RedirectOutcome {
    if error.domain == generalDomain && error.code == userCanceledAuthorizationFlow {
      if error.underlyingDomain == webAuthenticationSessionDomain && error.underlyingCode != webAuthenticationSessionCanceledLogin {
        // AppAuth reports a sheet that could not be shown (no or an invalid presentation context)
        // as a user cancel too.
        return launchFailure(error, kind: kind)
      }
      // The person closed the sheet or declined the system sign-in alert; also what a session
      // closed by cancel() reports, which arrives for a flow already settled.
      return .userCancelled(message: message(error))
    }
    if error.domain == generalDomain && error.code == programCanceledAuthorizationFlow {
      return .failed(RedirectError(code: ErrorCode.flowCancelled, message: message(error), nativeError: error.underlying))
    }
    if error.domain == authorizationDomain, let code = oauthCode(error) {
      // The provider's error parameter, which wins over the state check.
      return .redirect(
        Redirect(
          error: RedirectError(code: code, message: message(error), nativeError: error.underlying),
          state: error.redirectState, iss: error.redirectIss, result: nil))
    }
    if error.domain == authorizationDomain && error.code == oauthClientError {
      // AppAuth's state check failed: hand the coordinator the state the redirect carried.
      return .redirect(Redirect(error: nil, state: error.redirectState, iss: error.redirectIss, result: nil))
    }
    return launchFailure(error, kind: kind)
  }

  /// The browser step failed: `authentication_failed`, or `end_session_failed` for logout.
  static func launchFailure(_ error: ErrorFields, kind: FlowKind) -> RedirectOutcome {
    let code = kind == .authorize ? ErrorCode.authenticationFailed : ErrorCode.endSessionFailed
    return .failed(RedirectError(code: code, message: message(error), nativeError: error.underlying))
  }

  /// The OAuth `error` of an error in one of the OAuth domains.
  static func oauthCode(_ error: ErrorFields) -> String? {
    guard oauthDomains.contains(error.domain), let code = error.oauthError, !code.isEmpty else { return nil }
    return code
  }

  /// The provider's `error_description` when it sent one, else AppAuth's description (9.x).
  static func message(_ error: ErrorFields) -> String? {
    error.oauthErrorDescription ?? error.description ?? error.oauthError
  }
}
