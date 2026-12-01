import Foundation

// The requests the iOS core reads, as src/requests.ts defines them. Each keeps only the keys iOS
// uses; the android* keys are Android's to read.

struct ServiceConfigurationRequest: Equatable {
  var authorizationEndpoint: String?
  var tokenEndpoint: String?
  var registrationEndpoint: String?
  var endSessionEndpoint: String?

  init(
    authorizationEndpoint: String? = nil, tokenEndpoint: String? = nil, registrationEndpoint: String? = nil,
    endSessionEndpoint: String? = nil
  ) {
    self.authorizationEndpoint = authorizationEndpoint
    self.tokenEndpoint = tokenEndpoint
    self.registrationEndpoint = registrationEndpoint
    self.endSessionEndpoint = endSessionEndpoint
  }
}

/// `customHeaders`: headers per endpoint.
struct CustomHeaders: Equatable {
  var authorize: [String: String]?
  var token: [String: String]?
  var register: [String: String]?

  init(authorize: [String: String]? = nil, token: [String: String]? = nil, register: [String: String]? = nil) {
    self.authorize = authorize
    self.token = token
    self.register = register
  }
}

/// The keys every network call carries. Without `dangerouslyAllowInsecureHttpRequests`, the call's
/// session refuses plain `http://` before any request, as on Android; App Transport Security still
/// applies on top.
struct Connection: Equatable {
  var customHeaders: CustomHeaders?
  var additionalHeaders: [String: String]?
  /// Seconds; the iOS default of 60 when the app set none.
  var timeout: TimeInterval
  var dangerouslyAllowInsecureHttpRequests: Bool

  init(
    customHeaders: CustomHeaders? = nil, additionalHeaders: [String: String]? = nil,
    timeout: TimeInterval = ConnectionOptions.defaultTimeout, dangerouslyAllowInsecureHttpRequests: Bool = false
  ) {
    self.customHeaders = customHeaders
    self.additionalHeaders = additionalHeaders
    self.timeout = timeout
    self.dangerouslyAllowInsecureHttpRequests = dangerouslyAllowInsecureHttpRequests
  }
}

struct AuthorizeRequest {
  var issuer: String?
  var serviceConfiguration: ServiceConfigurationRequest?
  var connection: Connection
  var clientId: String
  var clientSecret: String?
  var redirectUrl: String
  var scopes: [String]
  var additionalParameters: [String: String]?
  var useNonce: Bool
  var usePKCE: Bool
  /// How the code exchange sends `clientSecret`; see `ClientAuthentication`.
  var clientAuthMethod: String
  var skipCodeExchange: Bool
  var iosCustomBrowser: String?
  var iosPrefersEphemeralSession: Bool

  init(
    issuer: String?, serviceConfiguration: ServiceConfigurationRequest? = nil, connection: Connection = Connection(),
    clientId: String, clientSecret: String? = nil, redirectUrl: String, scopes: [String],
    additionalParameters: [String: String]? = nil, useNonce: Bool = true, usePKCE: Bool = true,
    clientAuthMethod: String = "basic", skipCodeExchange: Bool = false, iosCustomBrowser: String? = nil,
    iosPrefersEphemeralSession: Bool = false
  ) {
    self.issuer = issuer
    self.serviceConfiguration = serviceConfiguration
    self.connection = connection
    self.clientId = clientId
    self.clientSecret = clientSecret
    self.redirectUrl = redirectUrl
    self.scopes = scopes
    self.additionalParameters = additionalParameters
    self.useNonce = useNonce
    self.usePKCE = usePKCE
    self.clientAuthMethod = clientAuthMethod
    self.skipCodeExchange = skipCodeExchange
    self.iosCustomBrowser = iosCustomBrowser
    self.iosPrefersEphemeralSession = iosPrefersEphemeralSession
  }
}

struct RefreshRequest {
  var issuer: String?
  var serviceConfiguration: ServiceConfigurationRequest?
  var connection: Connection
  var clientId: String
  var clientSecret: String?
  var redirectUrl: String
  var refreshToken: String
  var scopes: [String]
  var additionalParameters: [String: String]
  var clientAuthMethod: String

  init(
    issuer: String?, serviceConfiguration: ServiceConfigurationRequest? = nil, connection: Connection = Connection(),
    clientId: String, clientSecret: String? = nil, redirectUrl: String, refreshToken: String, scopes: [String] = [],
    additionalParameters: [String: String] = [:], clientAuthMethod: String = "basic"
  ) {
    self.issuer = issuer
    self.serviceConfiguration = serviceConfiguration
    self.connection = connection
    self.clientId = clientId
    self.clientSecret = clientSecret
    self.redirectUrl = redirectUrl
    self.refreshToken = refreshToken
    self.scopes = scopes
    self.additionalParameters = additionalParameters
    self.clientAuthMethod = clientAuthMethod
  }
}

/// How a token request authenticates the client, as on Android: none without a client secret;
/// `post` sends the secret in the form body (`client_secret_post`); any other method, `basic` by
/// default, sends it in an HTTP Basic header (`client_secret_basic`). Without a header secret,
/// AppAuth puts `client_id` in the body.
enum ClientAuthentication: Equatable {
  case none
  case basic(secret: String)
  case post(secret: String)

  init(secret: String?, method: String) {
    guard let secret else {
      self = .none
      return
    }
    self = method == "post" ? .post(secret: secret) : .basic(secret: secret)
  }

  /// The secret for AppAuth's HTTP Basic header.
  var headerSecret: String? {
    if case .basic(let secret) = self { return secret }
    return nil
  }

  /// The token request's extra form fields with the client secret added for `post`, where it wins
  /// over a `client_secret` among them, as on Android. Nil when there are none.
  func bodyParameters(_ parameters: [String: String]?) -> [String: String]? {
    guard case .post(let secret) = self else { return parameters }
    return (parameters ?? [:]).merging(["client_secret": secret]) { _, secret in secret }
  }
}

struct RegisterRequest {
  var issuer: String?
  var serviceConfiguration: ServiceConfigurationRequest?
  var connection: Connection
  var redirectUrls: [String]
  var responseTypes: [String]?
  var grantTypes: [String]?
  var subjectType: String?
  var tokenEndpointAuthMethod: String?
  var additionalParameters: [String: String]?

  init(
    issuer: String?, serviceConfiguration: ServiceConfigurationRequest? = nil, connection: Connection = Connection(),
    redirectUrls: [String], responseTypes: [String]? = nil, grantTypes: [String]? = nil, subjectType: String? = nil,
    tokenEndpointAuthMethod: String? = nil, additionalParameters: [String: String]? = nil
  ) {
    self.issuer = issuer
    self.serviceConfiguration = serviceConfiguration
    self.connection = connection
    self.redirectUrls = redirectUrls
    self.responseTypes = responseTypes
    self.grantTypes = grantTypes
    self.subjectType = subjectType
    self.tokenEndpointAuthMethod = tokenEndpointAuthMethod
    self.additionalParameters = additionalParameters
  }
}

/// Logout carries no headers or timeout: its discovery uses no headers and the default timeout.
struct LogoutRequest {
  var issuer: String?
  var serviceConfiguration: ServiceConfigurationRequest?
  var idToken: String
  var postLogoutRedirectUrl: String
  var additionalParameters: [String: String]?
  var dangerouslyAllowInsecureHttpRequests: Bool
  var iosCustomBrowser: String?
  var iosPrefersEphemeralSession: Bool

  init(
    issuer: String?, serviceConfiguration: ServiceConfigurationRequest? = nil, idToken: String,
    postLogoutRedirectUrl: String, additionalParameters: [String: String]? = nil,
    dangerouslyAllowInsecureHttpRequests: Bool = false, iosCustomBrowser: String? = nil,
    iosPrefersEphemeralSession: Bool = false
  ) {
    self.issuer = issuer
    self.serviceConfiguration = serviceConfiguration
    self.idToken = idToken
    self.postLogoutRedirectUrl = postLogoutRedirectUrl
    self.additionalParameters = additionalParameters
    self.dangerouslyAllowInsecureHttpRequests = dangerouslyAllowInsecureHttpRequests
    self.iosCustomBrowser = iosCustomBrowser
    self.iosPrefersEphemeralSession = iosPrefersEphemeralSession
  }
}

/// RFC 7009 revocation. `revocationEndpoint` wins over discovery from `issuer`. No headers: the
/// request carries only its timeout and the insecure-http flag.
struct RevokeRequest {
  var issuer: String?
  var revocationEndpoint: String?
  var clientId: String
  /// Sent only with `includeBasicAuth`, in an HTTP Basic header.
  var clientSecret: String?
  var tokenToRevoke: String
  var sendClientId: Bool
  var includeBasicAuth: Bool
  /// Seconds; JS always sends it (15 s by default on both platforms).
  var timeout: TimeInterval
  var dangerouslyAllowInsecureHttpRequests: Bool

  init(
    issuer: String?, revocationEndpoint: String? = nil, clientId: String, clientSecret: String? = nil,
    tokenToRevoke: String, sendClientId: Bool = false, includeBasicAuth: Bool = false,
    timeout: TimeInterval = ConnectionOptions.defaultTimeout,
    dangerouslyAllowInsecureHttpRequests: Bool = false
  ) {
    self.issuer = issuer
    self.revocationEndpoint = revocationEndpoint
    self.clientId = clientId
    self.clientSecret = clientSecret
    self.tokenToRevoke = tokenToRevoke
    self.sendClientId = sendClientId
    self.includeBasicAuth = includeBasicAuth
    self.timeout = timeout
    self.dangerouslyAllowInsecureHttpRequests = dangerouslyAllowInsecureHttpRequests
  }
}
