package com.rnappauth.protocol

import android.net.Uri
import com.rnappauth.core.ServiceConfig
import com.rnappauth.flow.IssuerPolicy
import com.rnappauth.requests.AuthorizeRequest
import com.rnappauth.requests.LogoutRequest
import com.rnappauth.requests.RefreshRequest
import com.rnappauth.requests.RegisterRequest
import com.rnappauth.requests.ServiceConfigurationRequest
import net.openid.appauth.AppAuthConfiguration
import net.openid.appauth.AuthorizationRequest
import net.openid.appauth.AuthorizationServiceConfiguration
import net.openid.appauth.ClientAuthentication
import net.openid.appauth.ClientSecretBasic
import net.openid.appauth.ClientSecretPost
import net.openid.appauth.CodeVerifierUtil
import net.openid.appauth.EndSessionRequest
import net.openid.appauth.RegistrationRequest
import net.openid.appauth.ResponseTypeValues
import net.openid.appauth.TokenRequest
import net.openid.appauth.browser.BrowserMatcher
import org.json.JSONObject

/** Builds AppAuth's request and configuration objects from parsed requests, as 9.x built them. */
internal object AppAuthRequests {
  private const val ISS_PARAMETER_SUPPORTED = "authorization_response_iss_parameter_supported"
  private const val REVOCATION_ENDPOINT = "revocation_endpoint"
  private val NO_BROWSER = BrowserMatcher { false }

  /** Endpoints passed by the app. The issuer check needs a discovered issuer, so it does not apply. */
  fun configuration(endpoints: ServiceConfigurationRequest): ServiceConfig {
    val authorization = requireNotNull(endpoints.authorizationEndpoint) { "serviceConfiguration passed without an authorizationEndpoint" }
    val token = requireNotNull(endpoints.tokenEndpoint) { "serviceConfiguration passed without a tokenEndpoint" }
    val native =
      AuthorizationServiceConfiguration(
        Uri.parse(authorization),
        Uri.parse(token),
        endpoints.registrationEndpoint?.let(Uri::parse),
        endpoints.endSessionEndpoint?.let(Uri::parse),
      )
    return ServiceConfig(authorization, endpoints.endSessionEndpoint, IssuerPolicy.NONE, native)
  }

  /** A discovered (or deserialised) configuration, with the issuer policy its document states. */
  fun configuration(native: AuthorizationServiceConfiguration): ServiceConfig =
    ServiceConfig(
      native.authorizationEndpoint.toString(),
      native.endSessionEndpoint?.toString(),
      issuerPolicy(native),
      native,
      revocationEndpoint(native),
    )

  /** The document's `revocation_endpoint` when it is a non-empty string; AppAuth does not read it. */
  fun revocationEndpoint(configuration: AuthorizationServiceConfiguration): String? =
    (configuration.discoveryDoc?.docJson?.opt(REVOCATION_ENDPOINT) as? String)?.takeIf { it.isNotEmpty() }

  /** RFC 9207 policy from the discovery document; none when the endpoints were passed explicitly. */
  fun issuerPolicy(configuration: AuthorizationServiceConfiguration?): IssuerPolicy {
    val discovery = configuration?.discoveryDoc ?: return IssuerPolicy.NONE
    return IssuerPolicy(discovery.issuer, discovery.docJson.optBoolean(ISS_PARAMETER_SUPPORTED, false))
  }

  fun authorization(configuration: ServiceConfig, request: AuthorizeRequest): AuthorizationRequest {
    val builder =
      AuthorizationRequest.Builder(
        configuration.native as AuthorizationServiceConfiguration,
        requireNotNull(request.clientId) { "clientId is required" },
        ResponseTypeValues.CODE,
        Uri.parse(request.redirectUrl),
      )
    Parameters.scopeString(request.scopes)?.let(builder::setScope)
    val parameters = Parameters.splitAuthorization(request.additionalParameters)
    parameters.builtIn["display"]?.let(builder::setDisplay)
    parameters.builtIn["login_hint"]?.let(builder::setLoginHint)
    parameters.builtIn["prompt"]?.let(builder::setPrompt)
    parameters.builtIn["state"]?.let(builder::setState)
    parameters.builtIn["nonce"]?.let(builder::setNonce)
    parameters.builtIn["ui_locales"]?.let(builder::setUiLocales)
    parameters.builtIn["response_mode"]?.let(builder::setResponseMode)
    // JS checks that `claims` is a JSON object.
    parameters.builtIn["claims"]?.let { builder.setClaims(JSONObject(it)) }
    parameters.builtIn["claims_locales"]?.let(builder::setClaimsLocales)
    builder.setAdditionalParameters(parameters.additional)
    builder.setCodeVerifier(if (request.usePKCE) CodeVerifierUtil.generateRandomCodeVerifier() else null)
    if (!request.useNonce) {
      builder.setNonce(null)
    }
    return builder.build()
  }

  fun endSession(configuration: ServiceConfig, request: LogoutRequest): EndSessionRequest {
    val parameters = Parameters.splitEndSession(request.additionalParameters)
    val builder =
      EndSessionRequest.Builder(configuration.native as AuthorizationServiceConfiguration)
        .setIdTokenHint(request.idToken)
        .setPostLogoutRedirectUri(Uri.parse(request.postLogoutRedirectUrl))
    parameters.state?.let(builder::setState)
    builder.setAdditionalParameters(parameters.additional)
    return builder.build()
  }

  fun refresh(configuration: ServiceConfig, request: RefreshRequest): TokenRequest {
    val builder =
      TokenRequest.Builder(
        configuration.native as AuthorizationServiceConfiguration,
        requireNotNull(request.clientId) { "clientId is required" },
      )
        .setRefreshToken(request.refreshToken)
        .setRedirectUri(Uri.parse(request.redirectUrl))
    Parameters.scopeString(request.scopes)?.let(builder::setScope)
    val parameters = refreshParameters(request)
    if (parameters.isNotEmpty()) {
      builder.setAdditionalParameters(parameters)
    }
    return builder.build()
  }

  /**
   * What a refresh adds to AppAuth's own parameters (grant type, refresh token, redirect, scope): the
   * app's additional parameters as they are. The secret is never among them: client authentication
   * carries it, in the body for `post`, in the header for `basic` (one method per request, RFC 6749
   * section 2.3, as on iOS).
   */
  fun refreshParameters(request: RefreshRequest): Map<String, String> = request.additionalParameters.orEmpty()

  fun registration(configuration: ServiceConfig, request: RegisterRequest): RegistrationRequest {
    val builder =
      RegistrationRequest.Builder(
        configuration.native as AuthorizationServiceConfiguration,
        request.redirectUrls.orEmpty().map(Uri::parse),
      ).setAdditionalParameters(request.additionalParameters.orEmpty())
    request.responseTypes?.let(builder::setResponseTypeValues)
    request.grantTypes?.let(builder::setGrantTypeValues)
    request.subjectType?.let(builder::setSubjectType)
    request.tokenEndpointAuthMethod?.let(builder::setTokenEndpointAuthenticationMethod)
    return builder.build()
  }

  /** Client authentication for a token request; none without a secret. A missing method is `basic`. */
  fun clientAuthentication(clientSecret: String?, clientAuthMethod: String?): ClientAuthentication? =
    when {
      clientSecret == null -> null
      clientAuthMethod == "post" -> ClientSecretPost(clientSecret)
      else -> ClientSecretBasic(clientSecret)
    }

  /**
   * The AppAuth configuration for one token or registration call: its connection, the reader of its
   * replies ([TokenReplies] or [RegistrationReplies]), and its insecure mode. The library opens browsers itself, so the
   * call needs none; matching no browser keeps `AuthorizationService` from binding the Custom Tabs
   * service on every call.
   */
  fun appAuthConfiguration(connection: ConnectionOptions, replies: ReplyReader): AppAuthConfiguration =
    AppAuthConfiguration.Builder()
      .setBrowserMatcher(NO_BROWSER)
      .setConnectionBuilder(HttpConnectionBuilder(connection, replies))
      .setSkipIssuerHttpsCheck(connection.allowInsecureHttp)
      .build()
}
