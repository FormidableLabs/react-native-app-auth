---
"react-native-app-auth": patch
---

Android: a discovery that sends headers (`additionalHeaders`, or `customHeaders.authorize`) no longer reads or fills the shared discovery cache. Before, a document fetched with one call's headers, such as a tenant header, was served to later calls with other headers or none, and a call with headers could get a document fetched without them. iOS has no discovery cache.
