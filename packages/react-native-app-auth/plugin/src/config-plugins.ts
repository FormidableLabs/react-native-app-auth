import * as path from 'path';
import type * as ConfigPlugins from '@expo/config-plugins';
import type * as IosCodeMod from '@expo/config-plugins/build/ios/codeMod';

// The plugin uses the @expo/config-plugins that the app's `expo` depends on, so a strict install
// (pnpm, or Yarn without hoisting) works. Only the types come from our own copy. `expo` is looked
// up beside this package first, then from the project (the working directory), which is where it
// is when the package is linked from outside the app.
const resolveFromExpo = (request: string): string => {
  let expoPackage: string;
  try {
    expoPackage = require.resolve('expo/package.json', { paths: [__dirname, process.cwd()] });
  } catch {
    throw new Error(
      'react-native-app-auth config plugin: could not find the `expo` package. The plugin needs Expo SDK 57 or later in the app.'
    );
  }
  return require.resolve(request, { paths: [path.dirname(expoPackage)] });
};

export const configPlugins: typeof ConfigPlugins = require(resolveFromExpo('expo/config-plugins'));

// @expo/config-plugins exports no iOS code mod, so it is read from expo's copy by path.
export const iosCodeMod: typeof IosCodeMod = require(resolveFromExpo('@expo/config-plugins/build/ios/codeMod'));
