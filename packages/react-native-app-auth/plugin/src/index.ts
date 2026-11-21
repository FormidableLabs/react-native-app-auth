import { configPlugins } from './config-plugins';
import { AppAuthConfigPlugin, AppAuthProps } from './types';
import { assertSupportedExpoSdk } from './expo-version';
import { resolveOptions } from './options';
import { withAppAuthAppDelegate, withUrlSchemes, withBridgingHeader } from './ios';
import { withAppAuthAppBuildGradle } from './android';

export { getRedirectUrlScheme } from './options';

const { withPlugins, createRunOncePlugin } = configPlugins;
const packageJson = require('../../package.json');

const withAppAuth: AppAuthConfigPlugin = (config, props) => {
  assertSupportedExpoSdk(config);
  const { iosUrlScheme, androidRedirectScheme } = resolveOptions(props);
  const platformProps: AppAuthProps = {
    ios: { urlScheme: iosUrlScheme },
    android: { appAuthRedirectScheme: androidRedirectScheme },
  };

  return withPlugins(config, [
    // iOS
    withBridgingHeader,
    withAppAuthAppDelegate,
    [withUrlSchemes, platformProps],

    // Android
    [withAppAuthAppBuildGradle, platformProps],
  ]);
};

export default createRunOncePlugin(withAppAuth, packageJson.name, packageJson.version);
