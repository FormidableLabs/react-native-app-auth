import Foundation

// The requests the iOS core reads, as src/requests.ts defines them. Each keeps only the keys iOS
// uses; the android* keys are Android's to read.

public struct ServiceConfigurationRequest: Equatable {
  public var authorizationEndpoint: String?
  public var tokenEndpoint: String?
  public var registrationEndpoint: String?
  public var endSessionEndpoint: String?

  public init(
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
public struct CustomHeaders: Equatable {
  public var authorize: [String: String]?
  public var token: [String: String]?
  public var register: [String: String]?

  public init(authorize: [String: String]? = nil, token: [String: String]? = nil, register: [String: String]? = nil) {
    self.authorize = authorize
    self.token = token
    self.register = register
  }
}

/// The keys every network call carries. `dangerouslyAllowInsecureHttpRequests` is read and ignored:
/// on iOS, App Transport Security decides whether plain http is allowed (V11).
public struct Connection: Equatable {
  public var customHeaders: CustomHeaders?
  public var additionalHeaders: [String: String]?
  /// Seconds; the iOS default of 60 when the app set none.
  public var timeout: TimeInterval
  public var dangerouslyAllowInsecureHttpRequests: Bool

  public init(
    customHeaders: CustomHeaders? = nil, additionalHeaders: [String: String]? = nil,
    timeout: TimeInterval = ConnectionOptions.defaultTimeout, dangerouslyAllowInsecureHttpRequests: Bool = false
  ) {
    self.customHeaders = customHeaders
    self.additionalHeaders = additionalHeaders
    self.timeout = timeout
    self.dangerouslyAllowInsecureHttpRequests = dangerouslyAllowInsecureHttpRequests
  }
}

public struct AuthorizeRequest {
  public var issuer: String?
  public var serviceConfiguration: ServiceConfigurationRequest?
  public var connection: Connection
  public var clientId: String
  public var clientSecret: String?
  public var redirectUrl: String
  public var scopes: [String]
  public var additionalParameters: [String: String]?
  public var useNonce: Bool
  public var usePKCE: Bool
  /// Read and checked, but AppAuth-iOS chooses the client authentication itself: HTTP Basic whenever
  /// there is a client secret, as in 9.x.
  public var clientAuthMethod: String
  public var skipCodeExchange: Bool
  public var iosCustomBrowser: String?
  public var iosPrefersEphemeralSession: Bool

  public init(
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

public struct RefreshRequest {
  public var issuer: String?
  public var serviceConfiguration: ServiceConfigurationRequest?
  public var connection: Connection
  public var clientId: String
  public var clientSecret: String?
  public var redirectUrl: String
  public var refreshToken: String
  public var scopes: [String]
  public var additionalParameters: [String: String]
  public var clientAuthMethod: String

  public init(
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

public struct RegisterRequest {
  public var issuer: String?
  public var serviceConfiguration: ServiceConfigurationRequest?
  public var connection: Connection
  public var redirectUrls: [String]
  public var responseTypes: [String]?
  public var grantTypes: [String]?
  public var subjectType: String?
  public var tokenEndpointAuthMethod: String?
  public var additionalParameters: [String: String]?

  public init(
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
public struct LogoutRequest {
  public var issuer: String?
  public var serviceConfiguration: ServiceConfigurationRequest?
  public var idToken: String
  public var postLogoutRedirectUrl: String
  public var additionalParameters: [String: String]?
  public var dangerouslyAllowInsecureHttpRequests: Bool
  public var iosCustomBrowser: String?
  public var iosPrefersEphemeralSession: Bool

  public init(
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
