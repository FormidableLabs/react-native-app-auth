package com.rnappauth.core

import com.rnappauth.flow.Failure

/**
 * The pages a flow opens in the browser, `authorizationEndpoint` and `endSessionEndpoint`, whether
 * the app passed them or discovery found them, must use https; http only with
 * `dangerouslyAllowInsecureHttpRequests`. iOS applies the same rule (BrowserEndpoints.swift).
 */
internal object BrowserEndpoints {
  fun failure(endpoint: String?, name: String, allowInsecureHttp: Boolean): Failure? {
    if (endpoint == null) return null
    val scheme = endpoint.substringBefore(':', "").lowercase()
    if (scheme == "https" || (scheme == "http" && allowInsecureHttp)) return null
    return Failure(
      AppAuthCore.CONFIGURATION_ERROR,
      "$name $endpoint must use https; set dangerouslyAllowInsecureHttpRequests to allow http",
    )
  }

  fun require(
    result: ConfigurationResult,
    name: String,
    allowInsecureHttp: Boolean,
    endpoint: (ServiceConfig) -> String?,
  ): ConfigurationResult {
    if (result !is ConfigurationResult.Found) return result
    val failure = failure(endpoint(result.configuration), name, allowInsecureHttp) ?: return result
    return ConfigurationResult.Failed(failure)
  }
}
