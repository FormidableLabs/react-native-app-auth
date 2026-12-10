import AppAuth
#if SWIFT_PACKAGE
// AppAuth-iOS ships its core classes as a separate module under SwiftPM.
import AppAuthCore
#endif
import AuthenticationServices
import Foundation

// Copies the fields the core needs out of AppAuth's objects, so the result maps and the error
// mapping stay pure (ios/Core) and run in `swift test`.

extension ErrorFields {
  init(_ error: Error?) {
    assert(
      ErrorMapping.webAuthenticationSessionDomain == ASWebAuthenticationSessionErrorDomain
        && ErrorMapping.webAuthenticationSessionCanceledLogin == ASWebAuthenticationSessionError.Code.canceledLogin.rawValue,
      "ErrorMapping's copy of the ASWebAuthenticationSession error domain is stale")
    guard let error = error as NSError? else {
      self.init(domain: ErrorMapping.generalDomain, code: 0, description: "Unknown error")
      return
    }
    let oauth = error.userInfo[OIDOAuthErrorResponseErrorKey] as? [String: Any]
    let underlying = error.userInfo[NSUnderlyingErrorKey] as? NSError
    // A state mismatch carries the redirect's query in userInfo; an OAuth error carries it under
    // OIDOAuthErrorResponseErrorKey.
    self.init(
      domain: error.domain, code: error.code, description: error.localizedDescription,
      oauthError: oauth?[OIDOAuthErrorFieldError] as? String,
      oauthErrorDescription: oauth?[OIDOAuthErrorFieldErrorDescription] as? String,
      underlying: underlying?.localizedDescription,
      redirectState: (oauth?["state"] ?? error.userInfo["state"]) as? String,
      redirectIss: (oauth?["iss"] ?? error.userInfo["iss"]) as? String, underlyingDomain: underlying?.domain,
      underlyingCode: underlying?.code, redirectError: oauth == nil ? error.userInfo["error"] as? String : nil,
      redirectErrorDescription: oauth == nil ? error.userInfo["error_description"] as? String : nil)
  }
}

extension TokenFields {
  init(_ response: OIDTokenResponse) {
    self.init(
      accessToken: response.accessToken, accessTokenExpirationDate: response.accessTokenExpirationDate,
      idToken: response.idToken, refreshToken: response.refreshToken, tokenType: response.tokenType,
      additionalParameters: response.additionalParameters)
    self = readingReply()
  }
}

extension AuthorizationFields {
  init(_ response: OIDAuthorizationResponse) {
    self.init(
      authorizationCode: response.authorizationCode, state: response.state, scope: response.scope,
      accessToken: response.accessToken, accessTokenExpirationDate: response.accessTokenExpirationDate,
      idToken: response.idToken, tokenType: response.tokenType, additionalParameters: response.additionalParameters,
      codeVerifier: response.request.codeVerifier, nonce: response.request.nonce)
  }
}

extension RegistrationFields {
  init(_ response: OIDRegistrationResponse) {
    self.init(
      clientId: response.clientID, clientIdIssuedAt: response.clientIDIssuedAt, clientSecret: response.clientSecret,
      clientSecretExpiresAt: response.clientSecretExpiresAt, registrationAccessToken: response.registrationAccessToken,
      registrationClientUri: response.registrationClientURI?.absoluteString,
      tokenEndpointAuthMethod: response.tokenEndpointAuthenticationMethod,
      additionalParameters: response.additionalParameters)
  }
}

extension EndSessionFields {
  init(_ response: OIDEndSessionResponse) {
    self.init(
      state: response.state, idTokenHint: response.request.idTokenHint,
      postLogoutRedirectUri: response.request.postLogoutRedirectURL?.absoluteString,
      additionalParameters: (response.additionalParameters ?? [:]).compactMapValues { $0 as? String })
  }
}
