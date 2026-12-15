import AppAuth
#if SWIFT_PACKAGE
// AppAuth-iOS ships its core classes as a separate module under SwiftPM.
import AppAuthCore
#endif
import Foundation
import UIKit

/// Runs `work` on the main queue: at once when already there, else on its next turn. AppAuth calls
/// its network completions on the main queue; a session's callback comes from whatever delivered
/// the redirect or the `ASWebAuthenticationSession` completion, which is main in practice but not
/// documented as such.
func onMain(_ work: @escaping @MainActor () -> Void) {
  if Thread.isMainThread {
    MainActor.assumeIsolated(work)
  } else {
    DispatchQueue.main.async { MainActor.assumeIsolated(work) }
  }
}

/// The `Platform` the core runs on in an app: AppAuth-iOS 3.0 and UIKit. Each launch keeps its own
/// session, keyed by its request's `state`; each network call gets its own URLSession and its own
/// background task. Nothing here is shared between calls but those two maps.
@MainActor
final class AppAuthPlatform: Platform {
  /// The view controller to present from, or nil when no window is in the foreground.
  private let presenter: () -> UIViewController?
  /// Makes the module the redirect receiver for this launch; false when neither the AppDelegate
  /// (`RNAppAuthAuthorizationFlowManager`) nor an Expo AppDelegate subscriber forwards redirects.
  private let redirectForwarding: () -> Bool

  private var sessions: [String: OIDExternalUserAgentSession] = [:]
  private var backgroundTasks: Set<Int> = []
  private var loggedUnhandledURL = false

  #if targetEnvironment(macCatalyst)
    let opensCustomBrowsers = false
  #else
    let opensCustomBrowsers = true
  #endif

  init(presenter: @escaping () -> UIViewController?, redirectForwarding: @escaping () -> Bool) {
    self.presenter = presenter
    self.redirectForwarding = redirectForwarding
  }

  // MARK: Configuration

  /// Endpoints passed by the app, without an issuer, as in 9.x: the issuer check needs a discovered
  /// issuer, so it does not apply. Authorization and token endpoints are required, as on Android.
  func configuration(from endpoints: ServiceConfigurationRequest, issuer: String?) throws -> ServiceConfig {
    let authorization = try Self.url(endpoints.authorizationEndpoint, "authorizationEndpoint")
    let token = try Self.url(endpoints.tokenEndpoint, "tokenEndpoint")
    let registration = try endpoints.registrationEndpoint.map { try Self.url($0, "registrationEndpoint") }
    let endSession = try endpoints.endSessionEndpoint.map { try Self.url($0, "endSessionEndpoint") }
    let native = OIDServiceConfiguration(
      authorizationEndpoint: authorization, tokenEndpoint: token, issuer: nil, registrationEndpoint: registration,
      endSessionEndpoint: endSession)
    return ServiceConfig(
      issuerPolicy: .none, authorizationEndpoint: authorization.absoluteString, endSessionEndpoint: endSession?.absoluteString,
      native: native)
  }

  func fetchConfiguration(issuer: String, connection: ConnectionOptions, done: @escaping (ConfigurationResult) -> Void) {
    guard let url = URL(string: issuer) else {
      done(.failed(Failure(code: ErrorMapping.serviceConfigurationFetchError, message: "The issuer \(issuer) is not a URL")))
      return
    }
    withSession(connection) {
      OIDAuthorizationService.discoverConfiguration(forIssuer: url) { configuration, error in
        onMain {
          guard let configuration else {
            done(.failed(ErrorMapping.discovery(error.map { ErrorFields($0) })))
            return
          }
          done(
            .found(
              ServiceConfig(
                issuerPolicy: Self.issuerPolicy(configuration),
                authorizationEndpoint: configuration.authorizationEndpoint.absoluteString,
                endSessionEndpoint: configuration.endSessionEndpoint?.absoluteString,
                revocationEndpoint: Self.revocationEndpoint(configuration), native: configuration)))
        }
      }
    }
  }

  /// RFC 9207 policy from the discovery document, as Android reads it: the document's own issuer
  /// string, and `authorization_response_iss_parameter_supported` as a JSON boolean or "true".
  static func issuerPolicy(_ configuration: OIDServiceConfiguration) -> IssuerPolicy {
    guard let document = configuration.discoveryDocument?.discoveryDictionary else { return .none }
    let supported: Bool
    switch document["authorization_response_iss_parameter_supported"] {
    case let number as NSNumber where CFGetTypeID(number) == CFBooleanGetTypeID(): supported = number.boolValue
    case let string as String: supported = string.lowercased() == "true"
    default: supported = false
    }
    return IssuerPolicy(expectedIssuer: document["issuer"] as? String, required: supported)
  }

  /// AppAuth-iOS has no revocation endpoint property; the document's `revocation_endpoint` when it
  /// is a non-empty string.
  static func revocationEndpoint(_ configuration: OIDServiceConfiguration) -> String? {
    guard let endpoint = configuration.discoveryDocument?.discoveryDictionary["revocation_endpoint"] as? String,
      !endpoint.isEmpty
    else { return nil }
    return endpoint
  }

  func revoke(endpoint: String, request: RevokeRequest, connection: ConnectionOptions, done: @escaping (Settlement) -> Void) {
    let session = NetworkSession.make(connection)
    Revocation.post(endpoint: endpoint, request: request, session: session) { settlement in
      onMain { done(settlement) }
    }
    // The task keeps running; the session goes once it ends.
    session.finishTasksAndInvalidate()
  }

  // MARK: Sessions

  func launchAuthorization(
    _ configuration: ServiceConfig, request: AuthorizeRequest, shouldLaunch: @escaping (String?) -> Bool,
    done: @escaping (LaunchOutcome) -> Void, deliver: @escaping (Delivery) -> Void
  ) {
    let agent: OIDExternalUserAgent
    switch userAgent(request.iosCustomBrowser, request.iosPrefersEphemeralSession, .authorize) {
    case .failure(let failure):
      done(.failed(failure))
      return
    case .success(let found):
      agent = found
    }
    guard let redirectURL = URL(string: request.redirectUrl) else {
      done(.failed(.rejected(Failure(code: ErrorCode.configurationError, message: "redirectUrl is not a URL"))))
      return
    }
    let authorization = Self.authorizationRequest(configuration.native as! OIDServiceConfiguration, request, redirectURL)
    guard let state = authorization.state, shouldLaunch(state) else {
      done(.skipped)
      return
    }
    open(state, agent, .authorize, done, deliver) { agent, report in
      OIDAuthorizationService.present(authorization, externalUserAgent: agent) { response, error in
        guard let response else { return report(ErrorMapping.sessionOutcome(ErrorFields(error), kind: .authorize)) }
        report(
          .redirect(
            Redirect(
              error: nil, state: response.state, iss: response.additionalParameters?["iss"] as? String,
              result: ResultMaps.authorizeCode(AuthorizationFields(response)), response: response)))
      }
    }
  }

  func launchEndSession(
    _ configuration: ServiceConfig, request: LogoutRequest, shouldLaunch: @escaping (String?) -> Bool,
    done: @escaping (LaunchOutcome) -> Void, deliver: @escaping (Delivery) -> Void
  ) {
    let agent: OIDExternalUserAgent
    switch userAgent(request.iosCustomBrowser, request.iosPrefersEphemeralSession, .logout) {
    case .failure(let failure):
      done(.failed(failure))
      return
    case .success(let found):
      agent = found
    }
    guard let postLogoutRedirectURL = URL(string: request.postLogoutRedirectUrl) else {
      done(.failed(.rejected(Failure(code: ErrorCode.configurationError, message: "postLogoutRedirectUrl is not a URL"))))
      return
    }
    // A `state` in additionalParameters is the request's state, as on Android; otherwise AppAuth
    // generates one.
    var parameters = request.additionalParameters ?? [:]
    let endSession = OIDEndSessionRequest(
      configuration: configuration.native as! OIDServiceConfiguration, idTokenHint: request.idToken,
      postLogoutRedirectURL: postLogoutRedirectURL,
      state: parameters.removeValue(forKey: "state") ?? OIDAuthorizationRequest.generateState() ?? UUID().uuidString,
      additionalParameters: parameters)
    guard let state = endSession.state, shouldLaunch(state) else {
      done(.skipped)
      return
    }
    open(state, agent, .logout, done, deliver) { agent, report in
      OIDAuthorizationService.present(endSession, externalUserAgent: agent) { response, error in
        guard let response else { return report(ErrorMapping.sessionOutcome(ErrorFields(error), kind: .logout)) }
        report(.redirect(ErrorMapping.endSessionRedirect(EndSessionFields(response))))
      }
    }
  }

  func closeSession(state: String) {
    // Its callback reports a user cancel for this launch, which finds the flow already settled.
    sessions.removeValue(forKey: state)?.cancel()
  }

  /// A redirect URL from the AppDelegate (the custom-browser path; the default path's session
  /// receives its own). Handled only by the session of `state`, the launch the live flow waits on;
  /// with none, or a URL that is not this session's redirect, it is not ours.
  func resume(_ url: URL, state: String) -> Bool {
    guard let session = sessions[state] else { return false }
    do {
      try session.resumeExternalUserAgentFlow(url)
      return true
    } catch {
      if !loggedUnhandledURL {
        loggedUnhandledURL = true
        warn("Ignored a URL the authorization session did not accept: \(error.localizedDescription)")
      }
      return false
    }
  }

  // MARK: Network calls

  func exchangeCode(
    _ delivery: Delivery, connection: ConnectionOptions, client: ClientAuthentication,
    done: @escaping (Settlement) -> Void
  ) {
    guard case .redirect(let redirect) = delivery.outcome, let authorization = redirect.response as? OIDAuthorizationResponse,
      let code = authorization.authorizationCode
    else {
      done(.rejected(Failure(code: ErrorMapping.tokenExchangeFailed, message: "The authorization response has no code to exchange")))
      return
    }
    // AppAuth's tokenExchangeRequest(), with the client authentication of `client` (no extra
    // parameters, as in 9.x).
    let request = authorization.request
    let tokenRequest = OIDTokenRequest(
      configuration: request.configuration, grantType: OIDGrantTypeAuthorizationCode, authorizationCode: code,
      redirectURL: request.redirectURL, clientID: request.clientID, clientSecret: client.headerSecret, scope: nil,
      refreshToken: nil, codeVerifier: request.codeVerifier, additionalParameters: client.bodyParameters(nil),
      additionalHeaders: nil)
    // With the original response, AppAuth checks the ID token's nonce, issuer, audience, expiry and
    // iat against the request; without it, the nonce check is skipped.
    withSession(connection) {
      OIDAuthorizationService.perform(tokenRequest, originalAuthorizationResponse: authorization) { response, error in
        onMain {
          guard let response else {
            done(.rejected(ErrorMapping.failure(ErrorFields(error), fallback: ErrorMapping.tokenExchangeFailed)))
            return
          }
          let tokens = TokenFields(response)
          if let failure = ResultMaps.tokenReplyFailure(tokens, code: ErrorMapping.tokenExchangeFailed) {
            done(.rejected(failure))
            return
          }
          done(.success(ResultMaps.authorizeTokens(tokens, AuthorizationFields(authorization))))
        }
      }
    }
  }

  func refresh(
    _ configuration: ServiceConfig, request: RefreshRequest, connection: ConnectionOptions,
    done: @escaping (Settlement) -> Void
  ) {
    let client = ClientAuthentication(secret: request.clientSecret, method: request.clientAuthMethod)
    let tokenRequest = OIDTokenRequest(
      configuration: configuration.native as! OIDServiceConfiguration, grantType: OIDGrantTypeRefreshToken,
      authorizationCode: nil, redirectURL: URL(string: request.redirectUrl), clientID: request.clientId,
      clientSecret: client.headerSecret, scope: Self.scope(request.scopes), refreshToken: request.refreshToken,
      codeVerifier: nil, additionalParameters: client.bodyParameters(request.additionalParameters), additionalHeaders: nil)
    withSession(connection) {
      OIDAuthorizationService.perform(tokenRequest) { response, error in
        onMain {
          guard let response else {
            done(.rejected(ErrorMapping.failure(ErrorFields(error), fallback: ErrorMapping.tokenRefreshFailed)))
            return
          }
          let tokens = TokenFields(response)
          if let failure = ResultMaps.tokenReplyFailure(tokens, code: ErrorMapping.tokenRefreshFailed) {
            done(.rejected(failure))
            return
          }
          done(.success(ResultMaps.refresh(tokens)))
        }
      }
    }
  }

  func register(
    _ configuration: ServiceConfig, request: RegisterRequest, connection: ConnectionOptions,
    done: @escaping (Settlement) -> Void
  ) {
    var redirectURLs: [URL] = []
    for string in request.redirectUrls {
      guard let url = URL(string: string) else {
        done(.rejected(Failure(code: ErrorCode.configurationError, message: "redirectUrls has an entry that is not a URL")))
        return
      }
      redirectURLs.append(url)
    }
    let registration = OIDRegistrationRequest(
      configuration: configuration.native as! OIDServiceConfiguration, redirectURIs: redirectURLs,
      responseTypes: request.responseTypes, grantTypes: request.grantTypes, subjectType: request.subjectType,
      tokenEndpointAuthMethod: request.tokenEndpointAuthMethod, additionalParameters: request.additionalParameters)
    withSession(connection) {
      OIDAuthorizationService.perform(registration) { response, error in
        onMain {
          guard let response else {
            done(.rejected(ErrorMapping.failure(ErrorFields(error), fallback: ErrorMapping.registrationFailed)))
            return
          }
          let registration = RegistrationFields(response)
          if let failure = ResultMaps.registrationFailure(registration) {
            done(.rejected(failure))
            return
          }
          done(.success(ResultMaps.register(registration)))
        }
      }
    }
  }

  // MARK: Background work

  func beginBackgroundWork(_ name: String) -> Int {
    let task = BackgroundTask()
    task.id = UIApplication.shared.beginBackgroundTask(withName: "RNAppAuth \(name)") { [weak self] in
      // The system's time is up: end the task; the call itself carries on and settles as usual.
      onMain { self?.endBackgroundWork(task.id.rawValue) }
    }
    if task.id != .invalid { backgroundTasks.insert(task.id.rawValue) }
    return task.id.rawValue
  }

  func endBackgroundWork(_ id: Int) {
    if backgroundTasks.remove(id) != nil { UIApplication.shared.endBackgroundTask(UIBackgroundTaskIdentifier(rawValue: id)) }
  }

  func warn(_ message: String) {
    NSLog("[react-native-app-auth] %@", message)
  }

  func afterMainTurn(_ work: @escaping @MainActor () -> Void) {
    DispatchQueue.main.async { MainActor.assumeIsolated(work) }
  }

  // MARK: Helpers

  /// The single place every AppAuth network call starts: the call's own URLSession, with its
  /// own headers and timeout, is installed right before AppAuth reads it and removed right after.
  /// AppAuth reads `OIDURLSessionProvider.session` synchronously when it creates the request's task,
  /// so a deferred exchange uses its own flow's options whatever another call set in between, and
  /// an app that uses AppAuth directly gets its own session back.
  private func withSession(_ connection: ConnectionOptions, _ call: () -> Void) {
    let session = NetworkSession.make(connection)
    let previous = OIDURLSessionProvider.session()
    OIDURLSessionProvider.setSession(session)
    call()
    OIDURLSessionProvider.setSession(previous)
    // The task AppAuth created keeps running; the session goes once it ends.
    session.finishTasksAndInvalidate()
  }

  /// Presents one launch's session through the presentation agent, which reports whether it is
  /// showing. Every result of the session becomes a delivery addressed to this launch.
  private func open(
    _ state: String, _ inner: OIDExternalUserAgent, _ kind: FlowKind, _ done: @escaping (LaunchOutcome) -> Void,
    _ deliver: @escaping (Delivery) -> Void,
    present: (OIDExternalUserAgent, @escaping (RedirectOutcome) -> Void) -> OIDExternalUserAgentSession
  ) {
    let message = kind == .authorize ? "The authorization session could not be started" : "The logout session could not be started"
    let agent = PresentationAgent(
      inner, presented: { done(.presented) }, failed: { done(.failed(.startFailed(message: message))) })
    // Set when the callback has run, which it can do before `present` returns (an agent that
    // returned NO): such a session is finished and must not be kept.
    var finished = false
    let session = present(agent) { [weak self] outcome in
      onMain {
        finished = true
        self?.sessions.removeValue(forKey: state)
        deliver(Delivery(launchState: state, kind: kind, outcome: outcome))
      }
    }
    if !finished { sessions[state] = session }
  }

  /// The user agent for one launch. The module becomes the AppDelegate's redirect receiver on every
  /// launch; a custom browser needs that, because its redirect comes back through the AppDelegate.
  private func userAgent(_ browser: String?, _ ephemeral: Bool, _ kind: FlowKind) -> Result<OIDExternalUserAgent, LaunchFailure> {
    let forwarding = redirectForwarding()
    #if targetEnvironment(macCatalyst)
      // No custom browsers on Mac Catalyst; logout uses the Catalyst agent too.
      _ = forwarding
      _ = browser
      guard let presenting = presenter() else { return .failure(.startFailed(message: Self.noWindow(kind))) }
      guard let agent = OIDExternalUserAgentCatalyst(presenting: presenting, prefersEphemeralSession: ephemeral) else {
        return .failure(.startFailed(message: Self.noWindow(kind)))
      }
      return .success(agent)
    #else
      if let browser {
        guard forwarding else {
          return .failure(
            .rejected(
              Failure(
                code: ErrorCode.configurationError,
                message:
                  "iosCustomBrowser needs the AppDelegate to adopt RNAppAuthAuthorizationFlowManager and forward "
                  + "application:openURL:options: to authorizationFlowManagerDelegate, or, in an Expo app, "
                  + "the ExpoAdapterRNAppAuth pod (autolinked by Expo) must be installed")))
        }
        return Self.customBrowser(browser)
      }
      guard let presenting = presenter() else { return .failure(.startFailed(message: Self.noWindow(kind))) }
      guard let agent = OIDExternalUserAgentIOS(presenting: presenting, prefersEphemeralSession: ephemeral) else {
        return .failure(.startFailed(message: Self.noWindow(kind)))
      }
      return .success(agent)
    #endif
  }

  #if !targetEnvironment(macCatalyst)
    /// Safari needs no check. For the others the adapter checks the browser's scheme itself,
    /// and builds the agent without AppAuth's App Store fallback and its Info.plist assertion.
    static func customBrowser(_ name: String) -> Result<OIDExternalUserAgent, LaunchFailure> {
      let factory: OIDExternalUserAgentIOSCustomBrowser
      let scheme: String
      let title: String
      switch name {
      case "safari":
        return .success(OIDExternalUserAgentIOSCustomBrowser.customBrowserSafari())
      case "chrome":
        (factory, scheme, title) = (.customBrowserChrome(), "googlechromes", "Chrome")
      case "opera":
        (factory, scheme, title) = (.customBrowserOpera(), "opera-https", "Opera")
      case "firefox":
        (factory, scheme, title) = (.customBrowserFirefox(), "firefox", "Firefox")
      default:
        return .failure(.rejected(Failure(code: ErrorCode.configurationError, message: "Unknown iosCustomBrowser \(name)")))
      }
      guard let probe = URL(string: "\(scheme)://"), UIApplication.shared.canOpenURL(probe) else {
        return .failure(
          .browserNotFound(
            message: "\(title) is not installed, or the app's Info.plist has no LSApplicationQueriesSchemes entry for \(scheme)"))
      }
      guard let agent = OIDExternalUserAgentIOSCustomBrowser(urlTransformation: factory.urlTransformation, canOpenURLScheme: nil, appStore: nil)
      else {
        return .failure(.startFailed(message: "\(title) could not be used"))
      }
      return .success(agent)
    }
  #endif

  static func noWindow(_ kind: FlowKind) -> String {
    "No foreground window is available to present \(kind == .authorize ? "authorization" : "logout")."
  }

  static func url(_ string: String?, _ key: String) throws -> URL {
    guard let string else { throw ConfigurationError("serviceConfiguration passed without an \(key)") }
    guard let url = URL(string: string) else { throw ConfigurationError("serviceConfiguration.\(key) is not a URL") }
    return url
  }

  /// Scopes as one space-separated string; none when the list is empty, as on Android.
  static func scope(_ scopes: [String]) -> String? {
    scopes.isEmpty ? nil : scopes.joined(separator: " ")
  }

  /// The authorization request, as 9.x built it: a `state` or `nonce` in additionalParameters is
  /// used as the request's own and removed from the extra parameters. Like logout's, the request
  /// always has a state, so a skipped launch only ever means the coordinator declined it.
  static func authorizationRequest(
    _ configuration: OIDServiceConfiguration, _ request: AuthorizeRequest, _ redirectURL: URL
  ) -> OIDAuthorizationRequest {
    var parameters = request.additionalParameters ?? [:]
    let state = parameters.removeValue(forKey: "state") ?? OIDAuthorizationRequest.generateState() ?? UUID().uuidString
    let suppliedNonce = parameters.removeValue(forKey: "nonce")
    let nonce = request.useNonce ? (suppliedNonce ?? OIDAuthorizationRequest.generateState()) : nil
    let verifier = request.usePKCE ? OIDAuthorizationRequest.generateCodeVerifier() : nil
    return OIDAuthorizationRequest(
      configuration: configuration, clientId: request.clientId, clientSecret: request.clientSecret,
      scope: scope(request.scopes), redirectURL: redirectURL, responseType: OIDResponseTypeCode, state: state, nonce: nonce,
      codeVerifier: verifier, codeChallenge: OIDAuthorizationRequest.codeChallengeS256(forVerifier: verifier),
      codeChallengeMethod: verifier == nil ? nil : OIDOAuthorizationRequestCodeChallengeMethodS256,
      additionalParameters: parameters)
  }
}

extension LaunchFailure: Error {}

/// A background task id the expiry handler can read once `beginBackgroundTask` has returned it.
private final class BackgroundTask {
  var id = UIBackgroundTaskIdentifier.invalid
}
