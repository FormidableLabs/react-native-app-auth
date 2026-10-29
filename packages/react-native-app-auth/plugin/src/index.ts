import { configPlugins } from './config-plugins';
import { AppAuthConfigPlugin, AppAuthProps } from './types';
import { assertSupportedExpoSdk } from './expo-version';
import {
  withAppAuthAppDelegate,
  withAppAuthAppDelegateHeader,
  withUrlSchemes,
  withBridgingHeader,
} from './ios';
import { withAppAuthAppBuildGradle } from './android';

const { withPlugins, createRunOncePlugin } = configPlugins;
const packageJson = require('../../package.json');

const APP_LINKS_SETUP =
  'https://commerce.nearform.com/open-source/react-native-app-auth/docs/usage/manual-setup#several-schemes-or-an-https-app-links-redirect';

export const getRedirectUrlScheme = (redirectUrl?: string): string | undefined => {
  return redirectUrl?.split(':')[0];
};

// The plugin registers the scheme as a custom URL scheme. Registered as `https`, Android's exported
// redirect activity would claim every https link on the device; App Links need the manual setup.
const assertCustomScheme = (scheme: string | undefined): void => {
  if (!scheme) {
    throw new Error(
      'react-native-app-auth needs a scheme in the first entry of redirectUrls, such as com.example.app:/oauthredirect.'
    );
  }
  const lowercased = scheme.toLowerCase();
  if (lowercased === 'http' || lowercased === 'https') {
    throw new Error(
      `react-native-app-auth cannot register the "${lowercased}" scheme of the first redirect URL. The plugin registers a custom scheme only; for an https (App Links) redirect, see ${APP_LINKS_SETUP}`
    );
  }
};

const withAppAuth: AppAuthConfigPlugin = (config, props) => {
  assertSupportedExpoSdk(config);
  const redirectUrlScheme = getRedirectUrlScheme(props?.redirectUrls?.[0]);
  if (props?.redirectUrls) {
    assertCustomScheme(redirectUrlScheme);
  }

  // Transform redirectUrls configuration to platform-specific format
  const transformedProps: AppAuthProps = props?.redirectUrls ? {
    ios: {
      urlScheme: redirectUrlScheme,
    },
    android: {
      appAuthRedirectScheme: redirectUrlScheme,
    },
    ...props,
  } : (props || {});

  return withPlugins(config, [
    // iOS
    withBridgingHeader,
    withAppAuthAppDelegate,
    withAppAuthAppDelegateHeader,
    [withUrlSchemes, transformedProps],

    // Android
    [withAppAuthAppBuildGradle, transformedProps],
  ]);
};

export default createRunOncePlugin(withAppAuth, packageJson.name, packageJson.version);
