import Foundation

/// The parts of an `NSError` from AppAuth that decide how it is reported, copied out by the adapter.
struct ErrorFields: Equatable {
  var domain: String
  var code: Int
  /// `localizedDescription`.
  var description: String?
  /// The OAuth error response (`OIDOAuthErrorResponseErrorKey`): its `error` and `error_description`.
  var oauthError: String?
  var oauthErrorDescription: String?
  /// `NSUnderlyingErrorKey`'s `localizedDescription`, which JS exposes as `error.nativeError`
  /// (`ErrorMapping.nativeError`).
  var underlying: String?
  /// `NSUnderlyingErrorKey`'s domain and code: AppAuth wraps every `ASWebAuthenticationSession`
  /// error as a user cancel, and only these tell them apart.
  var underlyingDomain: String?
  var underlyingCode: Int?
  /// For a state mismatch, the redirect's own parameters, which AppAuth puts in `userInfo`. Only an
  /// end-session redirect can carry an `error` there: AppAuth checks an authorization's `error` first.
  var redirectState: String?
  var redirectIss: String?
  var redirectError: String?
  var redirectErrorDescription: String?

  init(
    domain: String, code: Int, description: String? = nil, oauthError: String? = nil, oauthErrorDescription: String? = nil,
    underlying: String? = nil, redirectState: String? = nil, redirectIss: String? = nil, underlyingDomain: String? = nil,
    underlyingCode: Int? = nil, redirectError: String? = nil, redirectErrorDescription: String? = nil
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
    self.redirectError = redirectError
    self.redirectErrorDescription = redirectErrorDescription
  }
}

/// How AppAuth-iOS errors become rejections and session outcomes, per the 10.0 column of
/// test-fixtures/result-shapes.json. The codes and messages are 9.x's, except that a provider's
/// OAuth `error` is passed through whatever its value, as Android does, and a dismissed sheet is
/// `user_cancelled`.
enum ErrorMapping {
  // AppAuth's domain strings (OIDError.h).
  static let generalDomain = "org.openid.appauth.general"
  static let authorizationDomain = "org.openid.appauth.oauth_authorization"
  static let tokenDomain = "org.openid.appauth.oauth_token"
  static let registrationDomain = "org.openid.appauth.oauth_registration"
  static let resourceServerDomain = "org.openid.appauth.resourceserver"
  static let httpDomain = "org.openid.appauth.remote-http"

  // OIDErrorCode values in the general domain.
  static let userCanceledAuthorizationFlow = -3
  static let programCanceledAuthorizationFlow = -4
  static let safariOpenError = -9
  static let idTokenFailedValidation = -15

  /// OIDErrorCodeOAuthClientError: in the authorization domain, the state check failed.
  static let oauthClientError = -0xEFFF

  /// `ASWebAuthenticationSessionErrorDomain`, as a string because the core imports only Foundation.
  /// The adapter asserts in debug builds that the two are equal.
  static let webAuthenticationSessionDomain = "com.apple.AuthenticationServices.WebAuthenticationSession"
  /// `ASWebAuthenticationSessionError.Code.canceledLogin`: the person closed the sheet. The other
  /// codes (2, 3) mean the sheet could not be shown.
  static let webAuthenticationSessionCanceledLogin = 1

  static let serviceConfigurationFetchError = "service_configuration_fetch_error"
  static let tokenExchangeFailed = "token_exchange_failed"
  static let tokenRefreshFailed = "token_refresh_failed"
  static let registrationFailed = "registration_failed"

  static let oauthDomains: Set<String> = [authorizationDomain, tokenDomain, registrationDomain]

  /// A failed network call (code exchange, refresh, registration): the provider's OAuth error when
  /// it sent one, else `fallback`. An ID token that fails AppAuth's checks (nonce, issuer, audience,
  /// expiry, `iat`) is not an OAuth error, so the exchange rejects `token_exchange_failed`.
  static func failure(_ error: ErrorFields, fallback: String) -> Failure {
    Failure(code: oauthCode(error) ?? fallback, message: message(error), nativeError: nativeError(error))
  }

  /// Discovery failed: always `service_configuration_fetch_error`, whatever AppAuth reported.
  static func discovery(_ error: ErrorFields?) -> Failure {
    Failure(
      code: serviceConfigurationFetchError, message: error.map(message) ?? "Failed to fetch configuration",
      nativeError: error.flatMap(nativeError))
  }

  /// What a session's error callback means for its flow. The coordinator decides the rest: a
  /// redirect with an error settles with it, and one whose state differs from the request's
  /// settles `authentication_error` (logout: `end_session_failed`).
  static func sessionOutcome(_ error: ErrorFields, kind: FlowKind) -> RedirectOutcome {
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
      return .failed(RedirectError(code: ErrorCode.flowCancelled, message: message(error), nativeError: nativeError(error)))
    }
    if error.domain == authorizationDomain, let code = oauthCode(error) {
      // The provider's error parameter, which counts only after the coordinator's state and issuer checks.
      return .redirect(
        Redirect(
          error: RedirectError(code: code, message: message(error), nativeError: nativeError(error)),
          state: error.redirectState, iss: error.redirectIss, result: nil))
    }
    if error.domain == authorizationDomain && error.code == oauthClientError {
      // AppAuth's state check failed: hand the coordinator the state the redirect carried, and its
      // error, so the coordinator checks them in its own order.
      let redirectError = error.redirectError.flatMap { code in
        code.isEmpty ? nil : RedirectError(code: code, message: error.redirectErrorDescription ?? code)
      }
      return .redirect(Redirect(error: redirectError, state: error.redirectState, iss: error.redirectIss, result: nil))
    }
    return launchFailure(error, kind: kind)
  }

  /// The end-session redirect AppAuth reported as a response. AppAuth-iOS builds a response even
  /// when the redirect carries an OAuth `error`, so that error is read here, as Android reads it,
  /// and counts only after the state check, like an authorization error.
  static func endSessionRedirect(_ fields: EndSessionFields) -> Redirect {
    if let code = fields.additionalParameters["error"], !code.isEmpty {
      let message = fields.additionalParameters["error_description"] ?? code
      return Redirect(error: RedirectError(code: code, message: message), state: fields.state, iss: nil, result: nil)
    }
    return Redirect(error: nil, state: fields.state, iss: nil, result: ResultMaps.endSession(fields))
  }

  /// The browser step failed: `authentication_failed`, or `end_session_failed` for logout.
  static func launchFailure(_ error: ErrorFields, kind: FlowKind) -> RedirectOutcome {
    let code = kind == .authorize ? ErrorCode.authenticationFailed : ErrorCode.endSessionFailed
    return .failed(RedirectError(code: code, message: message(error), nativeError: nativeError(error)))
  }

  /// The OAuth `error` of an error in one of the OAuth domains.
  static func oauthCode(_ error: ErrorFields) -> String? {
    guard oauthDomains.contains(error.domain), let code = error.oauthError, !code.isEmpty else { return nil }
    return code
  }

  /// The provider's `error_description` when it sent one, else AppAuth's description (9.x). An
  /// error of AppAuth's HTTP domain has the response body as its description, so it gets
  /// `httpSummary` instead, as does an error that repeats that description: AppAuth's error for a
  /// 4xx reply whose `error` is not a string.
  static func message(_ error: ErrorFields) -> String? {
    if let description = error.oauthErrorDescription { return description }
    if error.domain == httpDomain { return httpSummary(error.code) }
    if error.underlyingDomain == httpDomain, let status = error.underlyingCode, error.description == error.underlying {
      return httpSummary(status)
    }
    return error.description ?? error.oauthError
  }

  /// What JS gets as `error.nativeError`: the underlying error's description, except for an
  /// underlying error of AppAuth's HTTP domain, which holds the whole response body (it can hold
  /// tokens or session data), so only its status goes out.
  static func nativeError(_ error: ErrorFields) -> String? {
    if error.underlyingDomain == httpDomain, let status = error.underlyingCode { return httpSummary(status) }
    return error.underlying
  }

  static func httpSummary(_ status: Int) -> String {
    "HTTP status \(status)"
  }
}
