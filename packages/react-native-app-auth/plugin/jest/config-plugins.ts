// Jest stand-in for plugin/src/config-plugins.ts. The repository has no `expo`, so the tests use
// the @expo/config-plugins devDependency directly.
export const configPlugins = require('@expo/config-plugins');
export const iosCodeMod = require('@expo/config-plugins/build/ios/codeMod');
