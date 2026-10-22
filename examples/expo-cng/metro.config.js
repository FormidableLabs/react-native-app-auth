// The library is linked from this repository with `portal:` (see package.json), so Metro has to
// watch its folder. Its imports resolve from this app's node_modules, never from the library's
// own node_modules, which holds its dev dependencies (a different react-native among them).
const path = require('path');
const { getDefaultConfig } = require('expo/metro-config');

const libraryRoot = path.resolve(__dirname, '../../packages/react-native-app-auth');
const escapeRegExp = value => value.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');

const config = getDefaultConfig(__dirname);

config.watchFolders = [...config.watchFolders, libraryRoot];
config.resolver.blockList = [
  ...config.resolver.blockList,
  new RegExp(`^${escapeRegExp(path.join(libraryRoot, 'node_modules'))}[\\\\/]`),
];
config.resolver.nodeModulesPaths = [path.join(__dirname, 'node_modules')];

module.exports = config;
