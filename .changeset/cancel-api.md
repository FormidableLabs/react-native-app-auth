---
"react-native-app-auth": major
---

New `cancel()`: cancels the authorize or logout in flight and closes its browser. It resolves `true` and the flow rejects with `flow_cancelled`, or `false` when nothing was in flight or the code exchange had started.
