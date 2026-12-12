import XCTest
@testable import RNAppAuthCore

/// The module core over the fake platform: per-call options (I6), launch identity, the
/// presentation outcomes, `invalidate` and the configuration errors.
@MainActor
final class AppAuthCoreTests: XCTestCase {
  private var platform: FakePlatform!
  private var core: AppAuthCore!

  override func setUp() async throws {
    try await super.setUp()
    platform = FakePlatform()
    core = AppAuthCore(platform: platform)
  }

  // MARK: - Per-call options (I6, #1141)

  func testDeferredExchangeKeepsItsOwnOptions() {
    let a = authorize(connection: Connection(customHeaders: CustomHeaders(token: ["x-qa-call": "A"]), timeout: 30))
    present(0, state: "state-A")
    let b = Probe("refresh B")
    core.refresh(refreshRequest(Connection(additionalHeaders: ["x-qa-call": "B"], timeout: 5)), reply: b.settle)
    platform.refreshes[0].done(.success("refreshed"))
    redirect(0, state: "state-A", code: "code-A")

    XCTAssertEqual(platform.exchanges.count, 1)
    XCTAssertEqual(platform.exchanges[0].connection, ConnectionOptions(headers: ["x-qa-call": "A"], timeout: 30))
    XCTAssertEqual(platform.refreshes[0].connection, ConnectionOptions(headers: ["x-qa-call": "B"], timeout: 5))
    platform.exchanges[0].done(.success("tokens"))
    XCTAssertEqual(a.outcome, "result")
    XCTAssertEqual(b.outcome, "result")
  }

  func testEachCallUsesTheHeadersOfItsEndpoint() {
    let connection = Connection(
      customHeaders: CustomHeaders(authorize: ["h": "authorize"], token: ["h": "token"], register: ["h": "register"]),
      additionalHeaders: ["h": "all", "shared": "yes"], timeout: 12)
    _ = authorize(connection: connection)
    present(0, state: "s")
    redirect(0, state: "s", code: "c")
    platform.exchanges[0].done(.success("tokens"))
    core.refresh(refreshRequest(connection), reply: { _ in })
    core.register(RegisterRequest(issuer: "https://issuer.example", connection: connection, redirectUrls: ["x:/cb"]), reply: { _ in })
    core.logout(logoutRequest(), reply: { _ in })

    // Discovery for refresh and register carries additionalHeaders only: their endpoint's group is for
    // the POST.
    XCTAssertEqual(platform.discoveries.map(\.connection.headers), [
      ["h": "authorize", "shared": "yes"], ["h": "all", "shared": "yes"], ["h": "all", "shared": "yes"], [:],
    ])
    XCTAssertEqual(platform.discoveries.map(\.connection.timeout), [12, 12, 12, 60])
    XCTAssertEqual(platform.exchanges[0].connection.headers, ["h": "token", "shared": "yes"])
    XCTAssertEqual(platform.refreshes[0].connection.headers, ["h": "token", "shared": "yes"])
    XCTAssertEqual(platform.registrations[0].connection.headers, ["h": "register", "shared": "yes"])
  }

  func testEveryNetworkStepCarriesTheCallsInsecureHttpFlag() {
    for allow in [false, true] {
      platform = FakePlatform()
      core = AppAuthCore(platform: platform)
      let connection = Connection(dangerouslyAllowInsecureHttpRequests: allow)
      _ = authorize(connection: connection)
      present(0, state: "s")
      redirect(0, state: "s", code: "c")
      platform.exchanges[0].done(.success("tokens"))
      core.refresh(refreshRequest(connection), reply: { _ in })
      core.register(RegisterRequest(issuer: "https://issuer.example", connection: connection, redirectUrls: ["x:/cb"]), reply: { _ in })
      var logout = logoutRequest()
      logout.dangerouslyAllowInsecureHttpRequests = allow
      core.logout(logout, reply: { _ in })

      XCTAssertEqual(platform.discoveries.map(\.connection.allowInsecureHttp), [allow, allow, allow, allow])
      XCTAssertEqual(platform.exchanges[0].connection.allowInsecureHttp, allow)
      XCTAssertEqual(platform.refreshes[0].connection.allowInsecureHttp, allow)
      XCTAssertEqual(platform.registrations[0].connection.allowInsecureHttp, allow)
    }
  }

  func testEachFlowUsesTheIssuerPolicyItsOwnDiscoveryReported() {
    platform.discoveredPolicy = IssuerPolicy(expectedIssuer: "https://a.example", required: true)
    let a = authorize()
    present(0, state: "s")
    // A refresh discovering another policy in the meantime changes nothing for the flow.
    platform.discoveredPolicy = .none
    core.refresh(refreshRequest(), reply: { _ in })
    platform.launches[0].deliver(Delivery(launchState: "s", kind: .authorize, outcome: .redirect(Redirect(error: nil, state: "s", iss: nil, result: nil, response: "c"))))
    XCTAssertEqual(a.code, ErrorCode.authenticationError)
    XCTAssertEqual(platform.exchanges.count, 0)
  }

  // MARK: - Client authentication

  func testTheExchangeUsesTheClientAuthenticationOfItsAuthorizeRequest() {
    var request = authorizeRequest()
    request.clientSecret = "secret"
    request.clientAuthMethod = "post"
    core.authorize(request, reply: { _ in })
    present(0, state: "s")
    redirect(0, state: "s", code: "c")
    XCTAssertEqual(platform.exchanges[0].client, .post(secret: "secret"))
    platform.exchanges[0].done(.success("tokens"))

    _ = authorize()
    present(1, state: "t")
    redirect(1, state: "t", code: "c")
    XCTAssertEqual(platform.exchanges[1].client, ClientAuthentication.none)
  }

  func testClientAuthenticationFollowsTheMethodLikeAndroid() {
    XCTAssertEqual(ClientAuthentication(secret: nil, method: "post"), ClientAuthentication.none)
    XCTAssertEqual(ClientAuthentication(secret: "s", method: "basic"), .basic(secret: "s"))
    XCTAssertEqual(ClientAuthentication(secret: "s", method: "other"), .basic(secret: "s"))
    XCTAssertEqual(ClientAuthentication(secret: "s", method: "post"), .post(secret: "s"))

    // basic: the secret goes to AppAuth's Basic header and the body keeps the caller's fields.
    XCTAssertEqual(ClientAuthentication.basic(secret: "s").headerSecret, "s")
    XCTAssertNil(ClientAuthentication.basic(secret: "s").bodyParameters(nil))
    XCTAssertEqual(ClientAuthentication.basic(secret: "s").bodyParameters(["a": "1"]), ["a": "1"])
    // post: no header secret, so AppAuth sends client_id in the body, next to client_secret.
    XCTAssertNil(ClientAuthentication.post(secret: "s").headerSecret)
    XCTAssertEqual(ClientAuthentication.post(secret: "s").bodyParameters(nil), ["client_secret": "s"])
    XCTAssertEqual(
      ClientAuthentication.post(secret: "s").bodyParameters(["a": "1", "client_secret": "caller"]),
      ["a": "1", "client_secret": "s"])
    XCTAssertNil(ClientAuthentication.none.headerSecret)
    XCTAssertNil(ClientAuthentication.none.bodyParameters(nil))
  }

  // MARK: - Launch identity

  func testLateProgramCancelOfANeverSettlesB() {
    let a = authorize()
    present(0, state: "state-A")
    XCTAssertTrue(cancel())
    XCTAssertEqual(a.code, ErrorCode.flowCancelled)
    XCTAssertEqual(platform.closedSessions, ["state-A"])

    let b = authorize()
    present(1, state: "state-B")
    // The cancelled session reports its cancel (AppAuth's −3) once B is waiting.
    platform.launches[0].deliver(Delivery(launchState: "state-A", kind: .authorize, outcome: .userCancelled(message: "cancelled")))
    XCTAssertEqual(core.flowState, .awaitingRedirect)
    XCTAssertEqual(b.settlements, 0)
    XCTAssertEqual(core.ignoredEvents, 1)

    redirect(1, state: "state-B", code: "code-B")
    platform.exchanges[0].done(.success("tokens"))
    XCTAssertEqual(b.outcome, "result")
    XCTAssertEqual(b.settlements, 1)
    XCTAssertEqual(a.settlements, 1)
  }

  func testARedirectForAnotherLaunchIsIgnored() {
    let a = authorize()
    present(0, state: "state-A")
    platform.launches[0].deliver(redirectDelivery(launchState: "state-old", state: "state-old", code: "c"))
    XCTAssertEqual(a.settlements, 0)
    XCTAssertEqual(core.ignoredEvents, 1)
    XCTAssertEqual(core.redirectTarget(for: callback("code=c&state=state-A")), "state-A")
  }

  // MARK: - Presentation

  func testPresentationFailedBeforeShown() {
    let a = authorize()
    XCTAssertTrue(platform.launches[0].shouldLaunch("s"))
    platform.launches[0].done(.failed(.startFailed(message: "The session could not start")))
    // AppAuth then reports the agent's NO as −9 to the same launch.
    platform.launches[0].deliver(Delivery(launchState: "s", kind: .authorize, outcome: .failed(RedirectError(code: nil, message: "-9"))))
    XCTAssertEqual(a.code, ErrorCode.authenticationFailed)
    XCTAssertEqual(a.settlements, 1)

    let logout = Probe("logout")
    core.logout(logoutRequest(), reply: logout.settle)
    platform.launches[1].done(.failed(.startFailed(message: "No view controller to present from")))
    XCTAssertEqual(logout.code, ErrorCode.endSessionFailed)
    XCTAssertEqual(logout.settlements, 1)
  }

  func testDismissedAfterShown() {
    let a = authorize()
    present(0, state: "s")
    platform.launches[0].deliver(Delivery(launchState: "s", kind: .authorize, outcome: .userCancelled(message: "User cancelled flow")))
    XCTAssertEqual(a.code, ErrorCode.userCancelled)
    XCTAssertEqual(a.settlements, 1)
    XCTAssertEqual(platform.closedSessions, [])
  }

  func testBrowserNotFound() {
    let a = authorize()
    platform.launches[0].done(.failed(.browserNotFound(message: "chrome needs googlechromes in LSApplicationQueriesSchemes")))
    XCTAssertEqual(a.code, ErrorCode.browserNotFound)
  }

  func testCancelWhileDiscoveringOpensNoSession() {
    platform.deferDiscovery = true
    let a = authorize()
    XCTAssertTrue(cancel())
    XCTAssertEqual(a.code, ErrorCode.flowCancelled)
    XCTAssertEqual(platform.closedSessions, [])
    platform.runPendingDiscoveries()
    XCTAssertEqual(platform.launches.count, 0)
    XCTAssertEqual(a.settlements, 1)
  }

  func testCancelRightBeforeTheSessionOpensSkipsIt() {
    let a = authorize()
    XCTAssertTrue(cancel())
    XCTAssertFalse(platform.launches[0].shouldLaunch("s"))
    platform.launches[0].done(.skipped)
    XCTAssertEqual(a.code, ErrorCode.flowCancelled)
    XCTAssertEqual(a.settlements, 1)
    XCTAssertEqual(core.flowState, .settled)
  }

  func testCancelDuringTheExchangeIsANoOp() {
    let a = authorize()
    present(0, state: "s")
    redirect(0, state: "s", code: "c")
    XCTAssertFalse(cancel())
    XCTAssertEqual(platform.closedSessions, [])
    platform.exchanges[0].done(.success("tokens"))
    XCTAssertEqual(a.outcome, "result")
  }

  func testCancelWithNothingInFlight() {
    XCTAssertFalse(cancel())
  }

  func testAnOverlappingStartRejectsInProgress() {
    let a = authorize()
    let second = authorize()
    let logout = Probe("logout")
    core.logout(logoutRequest(), reply: logout.settle)
    XCTAssertEqual(second.code, ErrorCode.inProgress)
    XCTAssertEqual(logout.code, ErrorCode.inProgress)
    XCTAssertEqual(a.settlements, 0)
    XCTAssertEqual(platform.launches.count, 1)
  }

  func testSkipCodeExchangeSettlesWithTheRedirectResult() {
    let a = Probe("authorize")
    core.authorize(authorizeRequest(skipCodeExchange: true), reply: a.settle)
    present(0, state: "s")
    redirect(0, state: "s", code: "c")
    XCTAssertEqual(a.value as? String, "result:c")
    XCTAssertEqual(platform.exchanges.count, 0)
  }

  // MARK: - The redirect URL path

  func testRedirectTargetIsTheWaitingFlowsState() {
    let url = callback("code=c&state=s")
    XCTAssertNil(core.redirectTarget(for: url))
    _ = authorize()
    XCTAssertNil(core.redirectTarget(for: url))
    present(0, state: "s")
    XCTAssertEqual(core.redirectTarget(for: url), "s")
    redirect(0, state: "s", code: "c")
    XCTAssertNil(core.redirectTarget(for: url))
    platform.exchanges[0].done(.success("tokens"))
    XCTAssertNil(core.redirectTarget(for: url))
  }

  /// The URL path takes a URL whose single `state` is the live launch's, or a URL with no `state`,
  /// which the session then checks against its redirect URL and rejects; whatever the agent and the
  /// flow kind. A URL with another `state`, or more than one, is the app's.
  func testRedirectTargetTakesOnlyAURLAddressedToTheLiveLaunch() {
    for (kind, browser) in [(FlowKind.authorize, nil), (.authorize, "safari"), (.logout, nil), (.logout, "safari")] as [(FlowKind, String?)] {
      let platform = FakePlatform()
      let core = AppAuthCore(platform: platform)
      let probe = Probe("\(kind) \(browser ?? "default")")
      if kind == .authorize {
        var request = authorizeRequest()
        request.iosCustomBrowser = browser
        core.authorize(request, reply: probe.settle)
      } else {
        var request = logoutRequest()
        request.iosCustomBrowser = browser
        core.logout(request, reply: probe.settle)
      }
      XCTAssertTrue(platform.launches[0].shouldLaunch("live"))
      platform.launches[0].done(.presented)

      let target = { (query: String) in core.redirectTarget(for: self.callback(query)) }
      XCTAssertEqual(target("code=c&state=live"), "live", probe.label)
      // The provider's error, sent to the launch, still settles the flow through its session.
      XCTAssertEqual(target("error=access_denied&state=live"), "live", probe.label)
      XCTAssertNil(target("code=c&state=wrong"), probe.label)
      XCTAssertNil(target("error=access_denied&state=wrong"), probe.label)
      XCTAssertEqual(target("code=c"), "live", probe.label)
      XCTAssertEqual(target("error=access_denied"), "live", probe.label)
      XCTAssertNil(target("code=c&state="), probe.label)
      XCTAssertNil(target("code=c&state=live&state=live"), probe.label)
      XCTAssertNil(target("code=c&state=wrong&state=live"), probe.label)
      XCTAssertEqual(probe.settlements, 0, probe.label)
      XCTAssertEqual(core.flowState, .awaitingRedirect, probe.label)

      platform.launches[0].deliver(Delivery(launchState: "live", kind: kind, outcome: .userCancelled(message: "cancelled")))
      XCTAssertEqual(probe.settlements, 1, probe.label)
      XCTAssertNil(target("code=c&state=live"), probe.label)
    }
  }

  /// A custom-browser logout whose provider sends no `state` back: the URL goes to the session, whose
  /// state check fails, and the flow rejects at once, as the default sheet and Android do.
  func testAStatelessRedirectOnTheURLPathRejectsTheWaitingLogout() {
    var request = logoutRequest()
    request.iosCustomBrowser = "safari"
    let probe = Probe("logout")
    core.logout(request, reply: probe.settle)
    present(0, state: "s")

    XCTAssertEqual(core.redirectTarget(for: URL(string: "com.example:/logout")!), "s")
    // What AppAuth's session reports for that URL: its state check failed, with the redirect's (no) state.
    let mismatch = ErrorFields(domain: ErrorMapping.authorizationDomain, code: ErrorMapping.oauthClientError, description: "State mismatch")
    platform.launches[0].deliver(Delivery(launchState: "s", kind: .logout, outcome: ErrorMapping.sessionOutcome(mismatch, kind: .logout)))
    XCTAssertEqual(probe.code, ErrorCode.endSessionFailed)
    XCTAssertEqual(probe.settlements, 1)
    XCTAssertNil(core.redirectTarget(for: URL(string: "com.example:/logout")!))
  }

  /// The URL path reads the query as AppAuth does (OIDURLQueryComponent, form-urlencoded):
  /// '+' is a space, then percent-decoding. So it takes exactly the redirects AppAuth's own state
  /// check accepts.
  func testRedirectTargetReadsTheStateAsAppAuthDoes() {
    let rows: [(launchState: String, query: String, expected: String?)] = [
      ("a b", "code=c&state=a+b", "a b"),
      ("a b", "code=c&state=a%20b", "a b"),
      ("a+b", "code=c&state=a%2Bb", "a+b"),
      // AppAuth reads "a b", which is not the launch's state.
      ("a+b", "code=c&state=a+b", nil),
      ("a b", "error=access_denied&state=a+b", "a b"),
      ("a b", "code=c&state=a+b&state=a+b", nil),
    ]
    for (kind, browser) in [(FlowKind.authorize, nil), (.authorize, "safari"), (.logout, nil), (.logout, "safari")] as [(FlowKind, String?)] {
      for row in rows {
        let platform = FakePlatform()
        let core = AppAuthCore(platform: platform)
        let probe = Probe("\(kind) \(browser ?? "default") \(row.query)")
        if kind == .authorize {
          var request = authorizeRequest()
          request.iosCustomBrowser = browser
          core.authorize(request, reply: probe.settle)
        } else {
          var request = logoutRequest()
          request.iosCustomBrowser = browser
          core.logout(request, reply: probe.settle)
        }
        XCTAssertTrue(platform.launches[0].shouldLaunch(row.launchState), probe.label)
        platform.launches[0].done(.presented)

        XCTAssertEqual(core.redirectTarget(for: callback(row.query)), row.expected, probe.label)
        XCTAssertEqual(probe.settlements, 0, probe.label)
      }
    }
  }

  // MARK: - Resume

  func testResumeResolvesNull() {
    let probe = Probe("resume")
    core.resumePendingAuthorize(reply: probe.settle)
    XCTAssertEqual(probe.outcome, "null")
  }

  // MARK: - invalidate

  func testInvalidateSettlesNothingAndClosesTheSession() {
    let a = authorize()
    present(0, state: "s")
    let refresh = Probe("refresh")
    core.refresh(refreshRequest(), reply: refresh.settle)
    XCTAssertEqual(core.openBackgroundWork, 1)

    core.invalidate()
    XCTAssertEqual(platform.closedSessions, ["s"])
    XCTAssertEqual(platform.endedWork, [1])
    XCTAssertEqual(core.openBackgroundWork, 0)
    XCTAssertNil(core.redirectTarget(for: callback("code=c&state=s")))

    // The closed session and the refresh report late; nothing reaches the old promises.
    platform.launches[0].deliver(Delivery(launchState: "s", kind: .authorize, outcome: .userCancelled(message: "cancelled")))
    platform.refreshes[0].done(.success("refreshed"))
    XCTAssertEqual(a.settlements, 0)
    XCTAssertEqual(refresh.settlements, 0)
    XCTAssertEqual(platform.endedWork, [1])
  }

  func testInvalidateDuringTheExchangeEndsItsWork() {
    let a = authorize()
    present(0, state: "s")
    redirect(0, state: "s", code: "c")
    XCTAssertEqual(platform.begunWork, ["exchange"])
    core.invalidate()
    XCTAssertEqual(platform.endedWork, [1])
    XCTAssertEqual(platform.closedSessions, ["s"])
    platform.exchanges[0].done(.success("tokens"))
    XCTAssertEqual(a.settlements, 0)
    XCTAssertEqual(platform.endedWork, [1])
  }

  func testInvalidateWhileDiscoveringLaunchesNothing() {
    platform.deferDiscovery = true
    let a = authorize()
    core.invalidate()
    platform.runPendingDiscoveries()
    XCTAssertEqual(platform.launches.count, 0)
    XCTAssertEqual(a.settlements, 0)
    XCTAssertEqual(platform.closedSessions, [])
  }

  func testLogoutRedirectWithAnErrorRejectsWithIt() {
    let logout = Probe("logout")
    core.logout(logoutRequest(), reply: logout.settle)
    present(0, state: "s")
    let fields = EndSessionFields(
      state: "s", idTokenHint: "id-token", postLogoutRedirectUri: "com.example:/logout",
      additionalParameters: ["error": "access_denied", "error_description": "The session is locked"])
    platform.launches[0].deliver(Delivery(launchState: "s", kind: .logout, outcome: .redirect(ErrorMapping.endSessionRedirect(fields))))
    XCTAssertEqual(logout.settlements, 1)
    XCTAssertEqual(logout.code, "access_denied")
    XCTAssertEqual(logout.failure?.message, "The session is locked")

    let bare = Probe("logout")
    core.logout(logoutRequest(), reply: bare.settle)
    present(1, state: "t")
    let withoutDescription = EndSessionFields(state: "t", additionalParameters: ["error": "server_error"])
    platform.launches[1].deliver(
      Delivery(launchState: "t", kind: .logout, outcome: .redirect(ErrorMapping.endSessionRedirect(withoutDescription))))
    XCTAssertEqual(bare.code, "server_error")
    XCTAssertEqual(bare.failure?.message, "server_error")
  }

  func testLogoutAfterReloadIsIgnored() {
    let logout = Probe("logout")
    core.logout(logoutRequest(), reply: logout.settle)
    present(0, state: "s")
    core.invalidate()

    // The new module's core, on a new platform.
    let next = FakePlatform()
    let nextCore = AppAuthCore(platform: next)
    platform.launches[0].deliver(Delivery(launchState: "s", kind: .logout, outcome: .redirect(Redirect(error: nil, state: "s", iss: nil, result: "ok"))))
    XCTAssertEqual(logout.settlements, 0)
    XCTAssertEqual(nextCore.flowState, .idle)

    let a = Probe("authorize")
    nextCore.authorize(authorizeRequest(), reply: a.settle)
    XCTAssertTrue(next.launches[0].shouldLaunch("n"))
    next.launches[0].done(.presented)
    next.launches[0].deliver(redirectDelivery(launchState: "n", state: "n", code: "c"))
    next.exchanges[0].done(.success("tokens"))
    XCTAssertEqual(a.outcome, "result")
  }

  // MARK: - Background work

  func testEachNetworkCallHasItsOwnBackgroundWork() {
    let refresh = Probe("refresh")
    let register = Probe("register")
    core.refresh(refreshRequest(), reply: refresh.settle)
    core.register(RegisterRequest(issuer: "https://issuer.example", redirectUrls: ["x:/cb"]), reply: register.settle)
    XCTAssertEqual(platform.begunWork, ["refresh", "register"])
    platform.registrations[0].done(.rejected(Failure(code: "invalid_client_metadata", message: "bad")))
    platform.refreshes[0].done(.success("refreshed"))
    XCTAssertEqual(platform.endedWork, [2, 1])
    XCTAssertEqual(register.code, "invalid_client_metadata")
    XCTAssertEqual(refresh.outcome, "result")
    XCTAssertEqual(core.openBackgroundWork, 0)
  }

  // A refresh or registration started as the app goes to the background must not be suspended
  // mid-discovery, so its background work begins before discovery (as in 9.x).
  func testBackgroundWorkBeginsBeforeDiscovery() {
    platform.deferDiscovery = true
    let refresh = Probe("refresh")
    let register = Probe("register")
    core.refresh(refreshRequest(), reply: refresh.settle)
    core.register(RegisterRequest(issuer: "https://issuer.example", redirectUrls: ["x:/cb"]), reply: register.settle)
    XCTAssertEqual(platform.discoveries.count, 2)
    XCTAssertEqual(platform.begunWork, ["refresh", "register"])
    XCTAssertEqual(core.openBackgroundWork, 2)

    platform.runPendingDiscoveries()
    platform.refreshes[0].done(.success("refreshed"))
    platform.registrations[0].done(.success("registered"))
    XCTAssertEqual(platform.endedWork, [1, 2])
    XCTAssertEqual(refresh.outcome, "result")
    XCTAssertEqual(register.outcome, "result")
    XCTAssertEqual(core.openBackgroundWork, 0)
  }

  func testInvalidateDuringDiscoveryEndsTheCallsWork() {
    platform.deferDiscovery = true
    let refresh = Probe("refresh")
    core.refresh(refreshRequest(), reply: refresh.settle)
    core.invalidate()
    XCTAssertEqual(platform.endedWork, [1])
    platform.runPendingDiscoveries()
    XCTAssertEqual(platform.refreshes.count, 0)
    XCTAssertEqual(refresh.settlements, 0)
    XCTAssertEqual(platform.endedWork, [1])
  }

  // MARK: - Revoke

  func testRevokeUsesAnExplicitEndpointAsIsWithoutDiscovery() throws {
    let probe = revoke(endpoint: "https://other.example/oauth/revoke?tenant=a", timeout: 7, insecure: true)
    XCTAssertEqual(platform.discoveries.count, 0)
    XCTAssertEqual(platform.explicitConfigurations.count, 0)
    XCTAssertEqual(platform.revocations.map(\.endpoint), ["https://other.example/oauth/revoke?tenant=a"])
    XCTAssertEqual(try revocation(0).connection, ConnectionOptions(headers: [:], timeout: 7, allowInsecureHttp: true))
    try revocation(0).done(.success(nil))
    XCTAssertEqual(probe.outcome, "null")
  }

  func testRevokeDiscoversTheEndpointWithItsOwnConnection() throws {
    let probe = revoke(timeout: 9)
    XCTAssertEqual(platform.discoveries.map(\.issuer), ["https://issuer.example"])
    XCTAssertEqual(try XCTUnwrap(platform.discoveries.first).connection, ConnectionOptions(headers: [:], timeout: 9, allowInsecureHttp: false))
    XCTAssertEqual(platform.revocations.map(\.endpoint), ["https://issuer.example/revoke"])
    XCTAssertEqual(try revocation(0).connection, try XCTUnwrap(platform.discoveries.first).connection)
    XCTAssertEqual(try revocation(0).request.tokenToRevoke, "token")
    try revocation(0).done(.success(nil))
    XCTAssertEqual(probe.outcome, "null")
  }

  func testRevokeRejectsADiscoveryFailureWithoutPosting() throws {
    let failure = Failure(code: ErrorMapping.serviceConfigurationFetchError, message: "offline", nativeError: "The Internet connection appears to be offline.")
    platform.discoveryFailure = failure
    let probe = revoke()
    XCTAssertEqual(probe.failure, failure)
    XCTAssertEqual(platform.revocations.count, 0)
  }

  func testRevokeRejectsADocumentWithoutARevocationEndpoint() throws {
    platform.discoveredRevocationEndpoint = { _ in nil }
    let probe = revoke()
    XCTAssertEqual(
      probe.failure,
      Failure(code: ErrorMapping.serviceConfigurationFetchError, message: "The openid config does not specify a revocation endpoint"))
    XCTAssertEqual(platform.revocations.count, 0)
  }

  func testRevokeWithoutIssuerOrEndpointIsAConfigurationError() throws {
    let probe = Probe("revoke")
    core.revoke(RevokeRequest(issuer: nil, clientId: "client", tokenToRevoke: "token"), reply: probe.settle)
    XCTAssertEqual(probe.code, ErrorCode.configurationError)
    XCTAssertEqual(platform.discoveries.count + platform.revocations.count, 0)
    XCTAssertEqual(core.openBackgroundWork, 0)
  }

  func testRevokePassesTheRejectionThrough() throws {
    let probe = revoke()
    let failure = Failure(code: Revocation.revokeFailed, message: "Token revocation failed with HTTP status 400")
    try revocation(0).done(.rejected(failure))
    XCTAssertEqual(probe.failure, failure)
  }

  func testRevokeDoesNotTakeTheFlowSlot() throws {
    let a = authorize()
    present(0, state: "s")
    let probe = revoke()
    try revocation(0).done(.success(nil))
    XCTAssertEqual(probe.outcome, "null")
    XCTAssertEqual(a.outcome, "pending")
    XCTAssertEqual(core.flowState, .awaitingRedirect)
  }

  func testRevokeHasItsOwnBackgroundWorkFromBeforeDiscovery() throws {
    platform.deferDiscovery = true
    let discovered = revoke()
    let explicit = revoke(endpoint: "https://issuer.example/r")
    XCTAssertEqual(platform.begunWork, ["revoke", "revoke"])
    XCTAssertEqual(core.openBackgroundWork, 2)
    try revocation(0).done(.success(nil))
    platform.runPendingDiscoveries()
    try revocation(1).done(.success(nil))
    XCTAssertEqual(platform.endedWork, [2, 1])
    XCTAssertEqual(core.openBackgroundWork, 0)
    XCTAssertEqual([discovered.outcome, explicit.outcome], ["null", "null"])
  }

  func testInvalidateDuringRevokeDiscoveryDropsIt() throws {
    platform.deferDiscovery = true
    let probe = revoke()
    core.invalidate()
    platform.runPendingDiscoveries()
    XCTAssertEqual(platform.revocations.count, 0)
    XCTAssertEqual(probe.settlements, 0)
    XCTAssertEqual(core.openBackgroundWork, 0)
  }

  // MARK: - Configuration errors

  func testADiscoveryFailureRejectsTheCall() {
    platform.discoveryFailure = Failure(code: "service_configuration_fetch_error", message: "offline")
    let a = authorize()
    let refresh = Probe("refresh")
    core.refresh(refreshRequest(), reply: refresh.settle)
    XCTAssertEqual(a.code, "service_configuration_fetch_error")
    XCTAssertEqual(refresh.code, "service_configuration_fetch_error")
    XCTAssertEqual(core.flowState, .settled)
    XCTAssertEqual(platform.launches.count, 0)
    // The refresh's background work covered the discovery and ends with it.
    XCTAssertEqual(platform.begunWork, ["refresh"])
    XCTAssertEqual(platform.endedWork, [1])
    XCTAssertEqual(core.openBackgroundWork, 0)
  }

  func testUnusableEndpointsRejectConfigurationError() {
    platform.configurationError = "serviceConfiguration.authorizationEndpoint is not a URL"
    let a = Probe("authorize")
    var request = authorizeRequest()
    request.serviceConfiguration = ServiceConfigurationRequest(authorizationEndpoint: "::", tokenEndpoint: "https://t")
    core.authorize(request, reply: a.settle)
    XCTAssertEqual(a.code, ErrorCode.configurationError)
    XCTAssertEqual(a.failure?.message, "serviceConfiguration.authorizationEndpoint is not a URL")
    XCTAssertEqual(platform.discoveries.count, 0)
  }

  /// Every row of test-fixtures/endpoint-urls.json, as the token endpoint of refresh and as
  /// authorize's endpoint: a rejected one fails before the platform sees the endpoints.
  func testEndpointUrlsFollowTheSharedFixture() throws {
    let fixture = try XCTUnwrap(loadFixtureJSON("endpoint-urls.json") as? [String: Any])
    for row in try XCTUnwrap(fixture["rows"] as? [[String: Any]]) {
      let id = try XCTUnwrap(row["id"] as? String)
      let url = try XCTUnwrap(row["url"] as? String)
      let accepted = try XCTUnwrap(row["accepted"] as? Bool)
      platform = FakePlatform()
      core = AppAuthCore(platform: platform)
      let refreshed = Probe("refresh \(id)")
      var refresh = refreshRequest()
      refresh.serviceConfiguration = ServiceConfigurationRequest(authorizationEndpoint: "https://a.example/page", tokenEndpoint: url)
      core.refresh(refresh, reply: refreshed.settle)
      let authorized = Probe("authorize \(id)")
      var authorize = authorizeRequest(connection: Connection(dangerouslyAllowInsecureHttpRequests: true))
      authorize.serviceConfiguration = ServiceConfigurationRequest(authorizationEndpoint: url, tokenEndpoint: "https://t.example/token")
      core.authorize(authorize, reply: authorized.settle)
      if accepted {
        XCTAssertEqual(refreshed.outcome, "pending", id)
        XCTAssertEqual(authorized.outcome, "pending", id)
        XCTAssertEqual(platform.refreshes.count, 1, id)
        XCTAssertEqual(platform.launches.count, 1, id)
      } else {
        XCTAssertEqual(refreshed.failure?.message, "serviceConfiguration.tokenEndpoint is not a URL", id)
        XCTAssertEqual(authorized.failure?.message, "serviceConfiguration.authorizationEndpoint is not a URL", id)
        XCTAssertEqual([refreshed.code, authorized.code], [ErrorCode.configurationError, ErrorCode.configurationError], id)
        XCTAssertEqual(platform.explicitConfigurations.count, 0, id)
        XCTAssertEqual(platform.refreshes.count + platform.launches.count, 0, id)
      }
    }
  }

  func testBrowserEndpointsMustUseHttpsUnlessInsecureHttpIsAllowed() {
    // (endpoint, allowInsecureHttp, launches)
    let cases: [(String, Bool, Bool)] = [
      ("https://idp.example/page", false, true), ("HTTPS://idp.example/page", false, true),
      ("http://idp.example/page", false, false), ("http://127.0.0.1:9010/page", false, false),
      ("http://idp.example/page", true, true), ("ftp://idp.example/page", true, false), ("idp.example/page", true, false),
    ]
    for (endpoint, insecure, launches) in cases {
      for (kind, discovered) in [(FlowKind.authorize, false), (.authorize, true), (.logout, false), (.logout, true)] {
        platform = FakePlatform()
        core = AppAuthCore(platform: platform)
        let label = "\(kind) \(discovered ? "discovered" : "configured") \(endpoint) insecure=\(insecure)"
        let probe = Probe(label)
        if kind == .authorize {
          var request = authorizeRequest(connection: Connection(dangerouslyAllowInsecureHttpRequests: insecure))
          if discovered {
            platform.discoveredAuthorizationEndpoint = endpoint
          } else {
            request.serviceConfiguration = ServiceConfigurationRequest(authorizationEndpoint: endpoint, tokenEndpoint: "https://t")
          }
          core.authorize(request, reply: probe.settle)
        } else {
          var request = logoutRequest()
          request.dangerouslyAllowInsecureHttpRequests = insecure
          if discovered {
            platform.discoveredEndSessionEndpoint = endpoint
          } else {
            request.serviceConfiguration = ServiceConfigurationRequest(
              authorizationEndpoint: "https://a", tokenEndpoint: "https://t", endSessionEndpoint: endpoint)
          }
          core.logout(request, reply: probe.settle)
        }
        XCTAssertEqual(platform.launches.count, launches ? 1 : 0, label)
        if !launches {
          XCTAssertEqual(probe.code, ErrorCode.configurationError, label)
          let expected = !discovered && !endpoint.contains("://") ? "is not a URL" : "must use https"
          XCTAssertTrue(probe.failure?.message?.contains(expected) == true, label)
        }
      }
    }
  }

  func testNoIssuerAndNoEndpointsRejectsConfigurationError() {
    for call in ["authorize", "refresh", "register", "logout"] {
      let probe = Probe(call)
      switch call {
      case "authorize": core.authorize(AuthorizeRequest(issuer: nil, clientId: "c", redirectUrl: "x:/cb", scopes: []), reply: probe.settle)
      case "refresh": core.refresh(RefreshRequest(issuer: nil, clientId: "c", redirectUrl: "x:/cb", refreshToken: "r"), reply: probe.settle)
      case "register": core.register(RegisterRequest(issuer: nil, redirectUrls: ["x:/cb"]), reply: probe.settle)
      default: core.logout(LogoutRequest(issuer: nil, idToken: "i", postLogoutRedirectUrl: "x:/out"), reply: probe.settle)
      }
      XCTAssertEqual(probe.code, ErrorCode.configurationError, call)
    }
    XCTAssertEqual(platform.discoveries.count, 0)
  }

  func testLogoutWithoutAnEndSessionEndpointRejectsBeforeAnyLaunch() {
    let explicit = Probe("explicit")
    var request = logoutRequest()
    request.serviceConfiguration = ServiceConfigurationRequest(authorizationEndpoint: "https://a", tokenEndpoint: "https://t")
    core.logout(request, reply: explicit.settle)
    platform.discoveredEndSessionEndpoint = nil
    let discovered = Probe("discovered")
    core.logout(logoutRequest(), reply: discovered.settle)

    for probe in [explicit, discovered] {
      XCTAssertEqual(probe.settlements, 1, probe.label)
      XCTAssertEqual(probe.code, ErrorCode.configurationError, probe.label)
      XCTAssertEqual(probe.failure?.message, "The service configuration has no endSessionEndpoint", probe.label)
    }
    XCTAssertTrue(platform.launches.isEmpty)
  }

  func testLogoutLaunchesWithAnExplicitEndSessionEndpoint() {
    var request = logoutRequest()
    request.serviceConfiguration = ServiceConfigurationRequest(
      authorizationEndpoint: "https://a", tokenEndpoint: "https://t", endSessionEndpoint: "https://e")
    core.logout(request, reply: Probe("logout").settle)
    XCTAssertEqual(platform.launches.count, 1)
  }

  func testExplicitEndpointsSkipDiscoveryAndCarryNoIssuerPolicy() {
    let a = Probe("authorize")
    var request = authorizeRequest()
    request.serviceConfiguration = ServiceConfigurationRequest(authorizationEndpoint: "https://a", tokenEndpoint: "https://t")
    core.authorize(request, reply: a.settle)
    XCTAssertEqual(platform.discoveries.count, 0)
    XCTAssertEqual(platform.launches[0].configuration.issuerPolicy, .none)
  }

  // MARK: - A custom-browser flow the person leaves

  func testReturningWithoutARedirectSettlesUserCancelledAfterOneTurn() {
    let a = authorizeInBrowser()
    present(0, state: "s")
    core.applicationDidEnterBackground()
    core.applicationDidBecomeActive()
    XCTAssertEqual(a.settlements, 0, "a redirect may still come in this turn")
    platform.runTurns()
    XCTAssertEqual(a.code, ErrorCode.userCancelled)
    XCTAssertEqual(a.settlements, 1)
    XCTAssertEqual(platform.closedSessions, ["s"])
    let b = authorizeInBrowser()
    XCTAssertEqual(b.settlements, 0, "the next authorize starts")
    XCTAssertEqual(platform.launches.count, 2)
  }

  func testARedirectBeforeTheTurnEndsIsExchanged() {
    let a = authorizeInBrowser()
    present(0, state: "s")
    core.applicationDidEnterBackground()
    core.applicationDidBecomeActive()
    redirect(0, state: "s", code: "c")
    platform.runTurns()
    XCTAssertEqual(platform.exchanges.count, 1)
    XCTAssertEqual(platform.closedSessions, [])
    platform.exchanges[0].done(.success("tokens"))
    XCTAssertEqual(a.outcome, "result")
    XCTAssertEqual(a.settlements, 1)
  }

  func testBecomingActiveWithoutLeavingTheAppSettlesNothing() {
    let a = authorizeInBrowser()
    present(0, state: "s")
    core.applicationDidBecomeActive()
    platform.runTurns()
    XCTAssertEqual(a.settlements, 0)
    XCTAssertEqual(core.flowState, .awaitingRedirect)
  }

  func testTheInAppSheetIsNeverTreatedAsLeft() {
    let a = authorize()
    present(0, state: "s")
    core.applicationDidEnterBackground()
    core.applicationDidBecomeActive()
    platform.runTurns()
    XCTAssertEqual(a.settlements, 0)
    XCTAssertEqual(core.flowState, .awaitingRedirect)
  }

  func testAPlatformWithoutCustomBrowsersNeverTreatsTheFlowAsLeft() {
    platform.opensCustomBrowsers = false
    let a = authorizeInBrowser()
    present(0, state: "s")
    core.applicationDidEnterBackground()
    core.applicationDidBecomeActive()
    platform.runTurns()
    XCTAssertEqual(a.settlements, 0)
    XCTAssertEqual(core.flowState, .awaitingRedirect)
    XCTAssertEqual(platform.closedSessions, [])
  }

  func testAnHttpsRedirectKeepsWaiting() {
    var request = authorizeRequest()
    request.iosCustomBrowser = "safari"
    request.redirectUrl = "https://app.example/callback"
    let a = Probe("authorize")
    core.authorize(request, reply: a.settle)
    present(0, state: "s")
    core.applicationDidEnterBackground()
    core.applicationDidBecomeActive()
    platform.runTurns()
    XCTAssertEqual(a.settlements, 0)
    XCTAssertEqual(core.flowState, .awaitingRedirect)
  }

  func testALaterLaunchIsNotSettledByAnEarlierLaunchsReturn() {
    let a = authorizeInBrowser()
    present(0, state: "A")
    core.applicationDidEnterBackground()
    core.applicationDidBecomeActive()
    XCTAssertTrue(cancel())
    let b = authorizeInBrowser()
    present(1, state: "B")
    platform.runTurns()
    XCTAssertEqual(a.code, ErrorCode.flowCancelled)
    XCTAssertEqual(b.settlements, 0)
    XCTAssertEqual(core.flowState, .awaitingRedirect)
    XCTAssertEqual(platform.closedSessions, ["A"])
  }

  func testAReturnBeforeTheBrowserShowedSettlesNothing() {
    let a = authorizeInBrowser()
    core.applicationDidEnterBackground()
    core.applicationDidBecomeActive()
    platform.runTurns()
    present(0, state: "s")
    XCTAssertEqual(a.settlements, 0)
    XCTAssertEqual(core.flowState, .awaitingRedirect)
  }

  func testALogoutInTheBrowserSettlesUserCancelledToo() {
    var request = logoutRequest()
    request.iosCustomBrowser = "safari"
    let a = Probe("logout")
    core.logout(request, reply: a.settle)
    present(0, state: "s")
    core.applicationDidEnterBackground()
    core.applicationDidBecomeActive()
    platform.runTurns()
    XCTAssertEqual(a.code, ErrorCode.userCancelled)
    XCTAssertEqual(platform.closedSessions, ["s"])
  }

  func testInvalidateBeforeTheTurnSettlesNothing() {
    let a = authorizeInBrowser()
    present(0, state: "s")
    core.applicationDidEnterBackground()
    core.applicationDidBecomeActive()
    core.invalidate()
    platform.runTurns()
    XCTAssertEqual(a.settlements, 0)
    XCTAssertEqual(platform.closedSessions, ["s"], "invalidate closes it; the turn adds nothing")
  }

  // MARK: - Helpers

  private func authorizeRequest(connection: Connection = Connection(), skipCodeExchange: Bool = false) -> AuthorizeRequest {
    AuthorizeRequest(
      issuer: "https://issuer.example", connection: connection, clientId: "client", redirectUrl: "com.example:/callback",
      scopes: ["openid"], skipCodeExchange: skipCodeExchange)
  }

  private func refreshRequest(_ connection: Connection = Connection()) -> RefreshRequest {
    RefreshRequest(
      issuer: "https://issuer.example", connection: connection, clientId: "client", redirectUrl: "com.example:/callback",
      refreshToken: "refresh-token")
  }

  private func logoutRequest() -> LogoutRequest {
    LogoutRequest(issuer: "https://issuer.example", idToken: "id-token", postLogoutRedirectUrl: "com.example:/logout")
  }

  private func revocation(_ index: Int) throws -> FakePlatform.RevokeCall {
    try XCTUnwrap(platform.revocations.indices.contains(index) ? platform.revocations[index] : nil)
  }

  private func revoke(endpoint: String? = nil, timeout: TimeInterval = 15, insecure: Bool = false) -> Probe {
    let probe = Probe("revoke")
    core.revoke(
      RevokeRequest(
        issuer: "https://issuer.example", revocationEndpoint: endpoint, clientId: "client", tokenToRevoke: "token",
        timeout: timeout, dangerouslyAllowInsecureHttpRequests: insecure),
      reply: probe.settle)
    return probe
  }

  private func authorize(connection: Connection = Connection()) -> Probe {
    let probe = Probe("authorize")
    core.authorize(authorizeRequest(connection: connection), reply: probe.settle)
    return probe
  }

  private func authorizeInBrowser() -> Probe {
    var request = authorizeRequest()
    request.iosCustomBrowser = "safari"
    let probe = Probe("authorize")
    core.authorize(request, reply: probe.settle)
    return probe
  }

  private func present(_ launch: Int, state: String) {
    XCTAssertTrue(platform.launches[launch].shouldLaunch(state))
    platform.launches[launch].done(.presented)
  }

  private func redirect(_ launch: Int, state: String, code: String) {
    platform.launches[launch].deliver(redirectDelivery(launchState: state, state: state, code: code))
  }

  private func callback(_ query: String) -> URL {
    URL(string: "com.example:/callback?\(query)")!
  }

  private func redirectDelivery(launchState: String, state: String, code: String) -> Delivery {
    Delivery(
      launchState: launchState, kind: .authorize,
      outcome: .redirect(Redirect(error: nil, state: state, iss: nil, result: "result:\(code)", response: code)))
  }

  private func cancel() -> Bool {
    var cancelled: Bool?
    core.cancel { settlement in
      if case .success(let value) = settlement { cancelled = value as? Bool }
    }
    return cancelled!
  }
}
