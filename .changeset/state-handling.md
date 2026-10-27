---
"react-native-app-auth": major
---

Each launch is now identified by its `state`, and a result for an earlier launch is ignored. An app-supplied `additionalParameters.state` must be new, unguessable and URL-safe for every launch.
