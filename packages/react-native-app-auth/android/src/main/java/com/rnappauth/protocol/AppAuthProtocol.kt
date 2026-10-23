package com.rnappauth.protocol

import android.content.Context
import android.net.Uri
import com.rnappauth.core.ConfigurationResult
import com.rnappauth.core.ExchangeOptions
import com.rnappauth.core.ServiceConfig
import com.rnappauth.flow.Delivery
import com.rnappauth.flow.Failure
import com.rnappauth.flow.RedirectOutcome
import com.rnappauth.flow.Settlement
import com.rnappauth.requests.RefreshRequest
import com.rnappauth.requests.RegisterRequest
import com.rnappauth.results.ResultMaps
import com.rnappauth.results.fields
import net.openid.appauth.AuthorizationException
import net.openid.appauth.AuthorizationResponse
import net.openid.appauth.AuthorizationService
import net.openid.appauth.AuthorizationServiceConfiguration
import net.openid.appauth.ClientAuthentication
import net.openid.appauth.TokenRequest
import net.openid.appauth.TokenResponse

/**
 * The HTTP side of AppAuth: discovery, the code exchange, refresh and registration. Every call
 * builds its own AuthorizationService with its own connection options and disposes of it on every
 * path. AppAuth runs the requests on its own executor and calls back on the main thread.
 */
class AppAuthProtocol(private val context: Context) {
  fun fetchConfiguration(issuer: String, connection: ConnectionOptions, done: (ConfigurationResult) -> Unit) {
    try {
      val discovery =
        Uri.parse(issuer).buildUpon()
          .appendPath(AuthorizationServiceConfiguration.WELL_KNOWN_PATH)
          .appendPath(AuthorizationServiceConfiguration.OPENID_CONFIGURATION_RESOURCE)
          .build()
      AuthorizationServiceConfiguration.fetchFromUrl(
        discovery,
        { configuration, error ->
          done(
            if (configuration != null) {
              ConfigurationResult.Found(AppAuthRequests.configuration(configuration))
            } else {
              ConfigurationResult.Failed(fetchFailure(error))
            },
          )
        },
        HttpConnectionBuilder(connection),
      )
    } catch (error: Exception) {
      done(ConfigurationResult.Failed(Failure(Failures.SERVICE_CONFIGURATION_FETCH_ERROR, error.message, error)))
    }
  }

  fun exchangeCode(delivery: Delivery, options: ExchangeOptions, done: (Settlement) -> Unit) {
    var service: AuthorizationService? = null
    try {
      val response = (delivery.outcome as RedirectOutcome.Redirect).response as AuthorizationResponse
      val request = response.createTokenExchangeRequest(options.additionalParameters)
      service = AuthorizationService(context, AppAuthRequests.appAuthConfiguration(options.connection, null))
      perform(
        service,
        request,
        AppAuthRequests.clientAuthentication(options.clientSecret, options.clientAuthMethod),
        Failures.TOKEN_EXCHANGE_FAILED,
        { token -> ResultMaps.authorizeTokens(token.fields(), response.fields()) },
        done,
      )
    } catch (error: Exception) {
      service?.dispose()
      done(Settlement.Rejected(Failures.unexpected(error)))
    }
  }

  fun refresh(configuration: ServiceConfig, request: RefreshRequest, connection: ConnectionOptions, done: (Settlement) -> Unit) {
    var service: AuthorizationService? = null
    try {
      val tokenRequest = AppAuthRequests.refresh(configuration, request)
      service = AuthorizationService(context, AppAuthRequests.appAuthConfiguration(connection, request.androidAllowCustomBrowsers))
      perform(
        service,
        tokenRequest,
        AppAuthRequests.clientAuthentication(request.clientSecret, request.clientAuthMethod),
        Failures.TOKEN_REFRESH_FAILED,
        { token -> ResultMaps.refresh(token.fields()) },
        done,
      )
    } catch (error: Exception) {
      service?.dispose()
      done(Settlement.Rejected(Failure(Failures.TOKEN_REFRESH_FAILED, error.message, error)))
    }
  }

  fun register(configuration: ServiceConfig, request: RegisterRequest, connection: ConnectionOptions, done: (Settlement) -> Unit) {
    var service: AuthorizationService? = null
    try {
      val registration = AppAuthRequests.registration(configuration, request)
      service = AuthorizationService(context, AppAuthRequests.appAuthConfiguration(connection, null))
      val owned = service
      owned.performRegistrationRequest(registration) { response, error ->
        owned.dispose()
        done(
          when {
            response != null -> Settlement.Success(ResultMaps.register(response.fields()))
            error != null -> Settlement.Rejected(Failures.from(error, Failures.REGISTRATION_FAILED))
            else -> Settlement.Rejected(Failure(Failures.REGISTRATION_FAILED, "No registration response"))
          },
        )
      }
    } catch (error: Exception) {
      service?.dispose()
      done(Settlement.Rejected(Failure(Failures.REGISTRATION_FAILED, error.message, error)))
    }
  }

  private fun perform(
    service: AuthorizationService,
    request: TokenRequest,
    authentication: ClientAuthentication?,
    fallbackCode: String,
    result: (TokenResponse) -> Map<String, Any>,
    done: (Settlement) -> Unit,
  ) {
    val callback =
      AuthorizationService.TokenResponseCallback { response, error ->
        service.dispose()
        val settlement =
          try {
            when {
              response != null -> Settlement.Success(result(response))
              error != null -> Settlement.Rejected(Failures.from(error, fallbackCode))
              else -> Settlement.Rejected(Failure(fallbackCode, "No token response"))
            }
          } catch (unexpected: Exception) {
            Settlement.Rejected(Failures.unexpected(unexpected))
          }
        done(settlement)
      }
    if (authentication != null) {
      service.performTokenRequest(request, authentication, callback)
    } else {
      service.performTokenRequest(request, callback)
    }
  }

  private fun fetchFailure(error: AuthorizationException?): Failure =
    Failure(
      code = Failures.SERVICE_CONFIGURATION_FETCH_ERROR,
      message = error?.localizedMessage ?: "Failed to fetch configuration",
      cause = error,
      nativeError = error?.cause?.localizedMessage,
    )
}
