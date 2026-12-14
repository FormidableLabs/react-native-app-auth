import { configPlugins } from './config-plugins';
import { AppAuthConfigPlugin } from './types';
import { assertSupportedExpoSdk } from './expo-version';
import { resolveOptions } from './options';
import { withUrlSchemes } from './ios';
import { withAppAuthAppBuildGradle, withRedirectActivitySchemes } from './android';

export { getRedirectUrlScheme } from './options';

const { withPlugins, createRunOncePlugin } = configPlugins;
const packageJson = require('../../package.json');

const withAppAuth: AppAuthConfigPlugin = (config, props) => {
  assertSupportedExpoSdk(config);
  const platformProps = resolveOptions(props);

  return withPlugins(config, [
    // iOS: an Expo AppDelegate subscriber in the ExpoAdapterRNAppAuth pod forwards redirect URLs.
    [withUrlSchemes, platformProps],

    // Android
    [withAppAuthAppBuildGradle, platformProps],
    [withRedirectActivitySchemes, platformProps],
  ]);
};

export default createRunOncePlugin(withAppAuth, packageJson.name, packageJson.version);
