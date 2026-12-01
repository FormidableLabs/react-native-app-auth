---
"react-native-app-auth": major
---

The package now ships CommonJS and ES module builds behind an `exports` map. Import from `react-native-app-auth` (or `react-native-app-auth/app.plugin.js` and `react-native-app-auth/package.json`); deep imports of other package files no longer resolve.
