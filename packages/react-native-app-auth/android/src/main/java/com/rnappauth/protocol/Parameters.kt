package com.rnappauth.protocol

/** How `additionalParameters` are split between AppAuth's builder fields and the request itself. */
internal object Parameters {
  /**
   * Parameters AppAuth's AuthorizationRequest takes through its builder; passing them as additional
   * parameters makes AppAuth throw. They belong to the browser request only.
   */
  val AUTHORIZATION_BUILT_IN = listOf("display", "login_hint", "prompt", "state", "nonce", "ui_locales", "response_mode")

  class Split(val builtIn: Map<String, String>, val additional: Map<String, String>)

  fun splitAuthorization(parameters: Map<String, String>?): Split {
    val all = parameters.orEmpty()
    return Split(
      builtIn = all.filterKeys { it in AUTHORIZATION_BUILT_IN },
      additional = all.filterKeys { it !in AUTHORIZATION_BUILT_IN },
    )
  }

  /** The code exchange sends the authorize call's other additional parameters, as 9.x did. */
  fun forCodeExchange(parameters: Map<String, String>?): Map<String, String> = splitAuthorization(parameters).additional

  /**
   * A refresh sends the app's additional parameters as they are. The secret travels only through
   * client authentication: in the body for `post`, in the header for `basic` (one method per request,
   * RFC 6749 section 2.3, as on iOS). 9.x also put it in the body under `basic`.
   */
  fun forRefresh(parameters: Map<String, String>?): Map<String, String> = parameters.orEmpty()

  class EndSessionSplit(val state: String?, val additional: Map<String, String>)

  /** End session takes `state` through its builder. */
  fun splitEndSession(parameters: Map<String, String>?): EndSessionSplit {
    val all = parameters.orEmpty()
    return EndSessionSplit(state = all["state"], additional = all - "state")
  }

  /** The space-separated scope string; `null` when the app sent no scopes. */
  fun scopeString(scopes: List<String>?): String? = scopes?.joinToString(" ")
}
