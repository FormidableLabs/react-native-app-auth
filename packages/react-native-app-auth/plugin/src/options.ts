import { configPlugins } from './config-plugins';
import { AppAuthProps, PlatformProps } from './types';

const { WarningAggregator } = configPlugins;

const PLUGIN = 'react-native-app-auth config plugin';
const APP_LINKS_SETUP =
  'https://commerce.nearform.com/open-source/react-native-app-auth/docs/usage/manual-setup#several-schemes-or-an-https-app-links-redirect';
const MISSING_SCHEME =
  'react-native-app-auth needs a scheme in the first entry of redirectUrls, such as com.example.app:/oauthredirect.';
// RFC 3986 section 3.1: scheme = ALPHA *( ALPHA / DIGIT / "+" / "-" / "." )
const SCHEME_PATTERN = /^[A-Za-z][A-Za-z0-9+.-]*$/;

const KNOWN_KEYS: Record<string, string[]> = {
  '': ['redirectUrls', 'ios', 'android'],
  ios: ['urlScheme'],
  android: ['appAuthRedirectScheme'],
};


export const getRedirectUrlScheme = (redirectUrl?: string): string | undefined => {
  return redirectUrl?.split(':')[0];
};

const isPlainObject = (value: unknown): value is Record<string, unknown> =>
  typeof value === 'object' && value !== null && !Array.isArray(value);

const assertKnownKeys = (value: Record<string, unknown>, block: string): void => {
  for (const key of Object.keys(value)) {
    if (!KNOWN_KEYS[block].includes(key)) {
      throw new Error(
        `${PLUGIN}: unknown option "${block ? `${block}.` : ''}${key}". The options are redirectUrls, ios.urlScheme and android.appAuthRedirectScheme.`
      );
    }
  }
};

const readBlock = (props: Record<string, unknown>, block: 'ios' | 'android', key: string): string | undefined => {
  const value = props[block];
  if (value === undefined) {
    return undefined;
  }
  if (!isPlainObject(value)) {
    throw new Error(`${PLUGIN}: ${block} must be an object.`);
  }
  assertKnownKeys(value, block);
  const scheme = value[key];
  if (scheme !== undefined && typeof scheme !== 'string') {
    throw new Error(`${PLUGIN}: ${block}.${key} must be a string.`);
  }
  return scheme;
};

// The plugin registers the scheme as a custom URL scheme. Registered as `https`, Android's exported
// redirect activity would claim every https link on the device; App Links need the manual setup.
const assertCustomScheme = (scheme: string | undefined): string => {
  if (!scheme) {
    throw new Error(MISSING_SCHEME);
  }
  const lowercased = scheme.toLowerCase();
  if (lowercased === 'http' || lowercased === 'https') {
    throw new Error(
      `react-native-app-auth cannot register the "${lowercased}" scheme for the redirect. The plugin registers a custom scheme only; for an https (App Links) redirect, see ${APP_LINKS_SETUP}`
    );
  }
  if (!SCHEME_PATTERN.test(scheme)) {
    throw new Error(
      `${PLUGIN}: "${scheme}" is not a valid URL scheme. A scheme starts with a letter and holds only letters, digits, "+", "-" and ".".`
    );
  }
  return scheme;
};

const isWebScheme = (scheme: string): boolean => ['http', 'https'].includes(scheme.toLowerCase());

// The schemes of the redirect URLs after the first, read as the first is: the text before the
// first ":", or the whole entry when it has none (a bare scheme, such as "oauthredirect"). An http
// or https URL is left out: App Links need the manual setup.
const laterSchemes = (redirectUrls: string[]): string[] =>
  redirectUrls.slice(1).flatMap(url => {
    const scheme = getRedirectUrlScheme(url);
    if (!scheme || !SCHEME_PATTERN.test(scheme)) {
      throw new Error(
        `${PLUGIN}: redirectUrls entry ${JSON.stringify(url)} has no valid URL scheme. A scheme starts with a letter and holds only letters, digits, "+", "-" and ".".`
      );
    }
    return isWebScheme(scheme) ? [] : [scheme];
  });

const unique = (schemes: string[]): string[] => [...new Set(schemes)];

// Checks the options and returns the schemes each platform registers: the scheme of every redirect
// URL, with the platform's own option, if it is set, in place of the first URL's scheme.
export const resolveOptions = (props: unknown): PlatformProps => {
  if (props === undefined || props === null) {
    throw new Error(MISSING_SCHEME);
  }
  if (!isPlainObject(props)) {
    throw new Error(`${PLUGIN}: the options must be an object, such as { "redirectUrls": ["com.example.app:/oauthredirect"] }.`);
  }
  assertKnownKeys(props, '');

  const { redirectUrls } = props as AppAuthProps;
  if (
    redirectUrls !== undefined &&
    (!Array.isArray(redirectUrls) || !redirectUrls.every(url => typeof url === 'string'))
  ) {
    throw new Error(`${PLUGIN}: redirectUrls must be an array of strings.`);
  }
  const iosOverride = readBlock(props, 'ios', 'urlScheme');
  const androidOverride = readBlock(props, 'android', 'appAuthRedirectScheme');

  const redirectUrlScheme = redirectUrls ? assertCustomScheme(getRedirectUrlScheme(redirectUrls[0])) : undefined;
  const iosUrlScheme = assertCustomScheme(iosOverride ?? redirectUrlScheme);
  const androidRedirectScheme = assertCustomScheme(androidOverride ?? redirectUrlScheme);
  const later = laterSchemes(redirectUrls ?? []);
  const extraRedirectSchemes = unique(later).filter(scheme => scheme !== androidRedirectScheme);

  for (const scheme of [androidRedirectScheme, ...extraRedirectSchemes]) {
    if (scheme !== scheme.toLowerCase()) {
      WarningAggregator.addWarningAndroid(
        'react-native-app-auth',
        `The redirect scheme "${scheme}" has upper-case letters. Android matches schemes case-sensitively, so a browser that lower-cases the redirect does not reach the app. Use a lower-case scheme.`
      );
    }
  }

  return {
    ios: { urlSchemes: unique([iosUrlScheme, ...later]) },
    android: { appAuthRedirectScheme: androidRedirectScheme, extraRedirectSchemes },
  };
};
