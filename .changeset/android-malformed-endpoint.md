---
"react-native-app-auth": patch
---

On Android, a `serviceConfiguration` endpoint that is not a URL with a scheme and a host now rejects with `configuration_error` (`serviceConfiguration.<key> is not a URL`) before any network or browser step, as on iOS. Before, Android accepted any string and the call failed later, at the step that used the endpoint, with that step's code. The two platforms read URLs differently at the edges: iOS accepts what `URL(string:)` parses, which includes a path with spaces, and Android accepts what `java.net.URI` parses with a scheme and an authority, so hosts such as `keycloak_dev` or `例え.jp` work.
