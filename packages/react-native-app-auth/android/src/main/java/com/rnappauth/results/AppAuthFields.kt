package com.rnappauth.results

import net.openid.appauth.AuthorizationResponse
import net.openid.appauth.EndSessionResponse
import net.openid.appauth.RegistrationResponse
import net.openid.appauth.TokenResponse

// Copies AppAuth's response fields into the plain classes ResultMaps reads.

fun TokenResponse.fields(): TokenFields =
  TokenFields(
    accessToken = accessToken,
    accessTokenExpirationTime = accessTokenExpirationTime,
    idToken = idToken,
    refreshToken = refreshToken,
    tokenType = tokenType,
    additionalParameters = additionalParameters,
  )

fun AuthorizationResponse.fields(): AuthorizationFields =
  AuthorizationFields(
    authorizationCode = authorizationCode,
    state = state,
    scope = scope,
    accessToken = accessToken,
    accessTokenExpirationTime = accessTokenExpirationTime,
    idToken = idToken,
    tokenType = tokenType,
    additionalParameters = additionalParameters,
    codeVerifier = request.codeVerifier,
    nonce = request.nonce,
  )

fun RegistrationResponse.fields(): RegistrationFields =
  RegistrationFields(
    clientId = clientId,
    clientIdIssuedAt = clientIdIssuedAt,
    clientSecret = clientSecret,
    clientSecretExpiresAt = clientSecretExpiresAt,
    registrationAccessToken = registrationAccessToken,
    registrationClientUri = registrationClientUri?.toString(),
    tokenEndpointAuthMethod = tokenEndpointAuthMethod,
    additionalParameters = additionalParameters,
  )

fun EndSessionResponse.fields(): EndSessionFields =
  EndSessionFields(
    state = state,
    idTokenHint = request.idTokenHint,
    postLogoutRedirectUri = request.postLogoutRedirectUri?.toString(),
  )
