---
"react-native-app-auth": major
---

New `isAppAuthError()` narrows a caught value, and the error-code types are exported. The codes now include `configuration_error`, `authentication_in_progress`, `user_cancelled`, `flow_cancelled`, `invalid_request` and the OpenID Connect codes `login_required`, `interaction_required`, `consent_required` and `account_selection_required`.
