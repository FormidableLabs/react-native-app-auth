---
"react-native-app-auth": patch
---

`customHeaders: {}` is now accepted as no custom headers, as its type allows. Before, it rejected with `configuration_error`. A `customHeaders` value that is not an object, such as a number or an array, still rejects.
