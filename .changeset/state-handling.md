---
"react-native-app-auth": major
---

Each sign-in is now identified by its `state`, and a redirect for an earlier sign-in is ignored. An app-supplied `additionalParameters.state` must be new, unguessable and URL-safe for every sign-in.
