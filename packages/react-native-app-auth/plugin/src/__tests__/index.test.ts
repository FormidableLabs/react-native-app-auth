import * as os from 'os';
import withAppAuth, { getRedirectUrlScheme } from '../index';

describe('getRedirectUrlScheme', () => {
  it('extracts a scheme from single-slash AppAuth redirect URLs', () => {
    expect(getRedirectUrlScheme('io.identityserver.demo:/oauthredirect')).toBe('io.identityserver.demo');
  });

  it('extracts a scheme from double-slash redirect URLs', () => {
    expect(getRedirectUrlScheme('rnaa-demo://oauthredirect')).toBe('rnaa-demo');
  });
});

describe('withAppAuth on iOS', () => {
  it.each(['57.0.0', '58.0.0'])(
    'leaves the AppDelegate and the Xcode project to the Expo AppDelegate subscriber on SDK %s',
    sdkVersion => {
      const config = withAppAuth(
        { name: 'Example', slug: 'example', sdkVersion, _internal: { projectRoot: os.tmpdir() } },
        { redirectUrls: ['com.example:/oauthredirect'] }
      );

      expect(Object.keys(config.mods?.ios ?? {}).sort()).toEqual(['infoPlist']);
    }
  );
});

describe('the redirect scheme', () => {
  const config = () => ({ name: 'Example', slug: 'example', sdkVersion: '57.0.0', _internal: { projectRoot: __dirname } });

  // An https scheme would make Android's exported redirect activity claim every https link on the
  // device; App Links need the manual setup.
  it.each(['https://app.example.com/callback', 'http://app.example.com/callback', 'HTTPS://app.example.com/cb', 'Http://x'])(
    'refuses the web URL %s and points at the manual App Links setup',
    redirectUrl => {
      expect(() => withAppAuth(config(), { redirectUrls: [redirectUrl, 'com.example.app:/oauth'] })).toThrow(
        /react-native-app-auth cannot register the "https?" scheme .*manual-setup#several-schemes-or-an-https-app-links-redirect/i
      );
    }
  );

  it.each(['', ':/oauth', '://oauth'])('refuses the first redirect URL %j, which has no scheme', redirectUrl => {
    expect(() => withAppAuth(config(), { redirectUrls: [redirectUrl] })).toThrow(
      'react-native-app-auth needs a scheme in the first entry of redirectUrls'
    );
  });

  it('refuses an empty redirectUrls list', () => {
    expect(() => withAppAuth(config(), { redirectUrls: [] })).toThrow(
      'react-native-app-auth needs a scheme in the first entry of redirectUrls'
    );
  });

  it.each(['com.example.app:/oauth', 'rnaa-demo://oauthredirect', 'https-app://cb', 'httpx:/cb'])(
    'accepts the custom scheme of %s',
    redirectUrl => {
      expect(() => withAppAuth(config(), { redirectUrls: [redirectUrl] })).not.toThrow();
    }
  );

  it('only checks the first redirect URL, the one it registers', () => {
    expect(() =>
      withAppAuth(config(), { redirectUrls: ['com.example.app:/oauth', 'https://app.example.com/callback'] })
    ).not.toThrow();
  });
});

describe('the plugin options', () => {
  const { WarningAggregator } = require('@expo/config-plugins');
  const fs = require('fs');
  const path = require('path');

  const config = () => ({ name: 'Example', slug: 'example', sdkVersion: '58.0.0', _internal: { projectRoot: __dirname } });
  const plugin = (props: unknown) => withAppAuth(config(), props as any);

  const iosScheme = async (props: unknown): Promise<string[]> => {
    const result = await plugin(props).mods!.ios!.infoPlist!({
      ...config(),
      modResults: {},
      modRequest: { projectRoot: __dirname, platformProjectRoot: __dirname, platform: 'ios', modName: 'infoPlist' },
    } as any);
    return (result.modResults.CFBundleURLTypes ?? []).flatMap((type: any) => type.CFBundleURLSchemes);
  };

  const androidGradle = async (props: unknown): Promise<string> => {
    const projectRoot = fs.mkdtempSync(path.join(os.tmpdir(), 'rnaa-options-'));
    try {
      const gradlePath = path.join(projectRoot, 'android', 'app', 'build.gradle');
      fs.mkdirSync(path.dirname(gradlePath), { recursive: true });
      fs.writeFileSync(gradlePath, 'android {\n    defaultConfig {\n    }\n}\n');
      await plugin(props).mods!.android!.dangerous!({
        ...config(),
        modResults: {},
        modRequest: { projectRoot, platformProjectRoot: path.join(projectRoot, 'android'), platform: 'android', modName: 'dangerous' },
      } as any);
      return fs.readFileSync(gradlePath, 'utf8');
    } finally {
      fs.rmSync(projectRoot, { recursive: true, force: true });
    }
  };

  it.each([
    ['no options', undefined],
    ['an empty object', {}],
  ])('fails prebuild with %s, naming redirectUrls', (_, props) => {
    expect(() => plugin(props)).toThrow('react-native-app-auth needs a scheme in the first entry of redirectUrls');
  });

  it.each([
    [{ redirectUrl: ['com.example:/cb'] }, 'redirectUrl'],
    [{ redirectUrls: ['com.example:/cb'], scheme: 'com.example' }, 'scheme'],
    [{ redirectUrls: ['com.example:/cb'], ios: { scheme: 'com.example' } }, 'ios.scheme'],
    [{ redirectUrls: ['com.example:/cb'], android: { redirectScheme: 'com.example' } }, 'android.redirectScheme'],
  ])('rejects the unknown option in %j', (props, key) => {
    expect(() => plugin(props)).toThrow(`react-native-app-auth config plugin: unknown option "${key}"`);
  });

  it.each([
    ['a string', 'com.example:/cb'],
    ['a number entry', [42]],
    ['a null entry', ['com.example:/cb', null]],
    ['an object', { 0: 'com.example:/cb' }],
  ])('rejects redirectUrls given as %s', (_, redirectUrls) => {
    expect(() => plugin({ redirectUrls })).toThrow(
      'react-native-app-auth config plugin: redirectUrls must be an array of strings'
    );
  });

  it.each([
    [{ redirectUrls: ['com.example:/cb'], ios: 'com.example' }, 'ios must be an object'],
    [{ redirectUrls: ['com.example:/cb'], android: ['com.example'] }, 'android must be an object'],
    [{ redirectUrls: ['com.example:/cb'], ios: { urlScheme: 7 } }, 'ios.urlScheme must be a string'],
    [{ redirectUrls: ['com.example:/cb'], android: { appAuthRedirectScheme: null } }, 'android.appAuthRedirectScheme must be a string'],
    ['com.example:/cb', 'the options must be an object'],
  ])('rejects the option types in %j', (props, message) => {
    expect(() => plugin(props)).toThrow(`react-native-app-auth config plugin: ${message}`);
  });

  it.each([
    { ios: { urlScheme: 'https' } },
    { ios: { urlScheme: 'HTTP' } },
    { android: { appAuthRedirectScheme: 'https' } },
    { android: { appAuthRedirectScheme: 'Http' } },
  ])('applies the https guard to the platform scheme in %j', overrides => {
    expect(() => plugin({ redirectUrls: ['com.example:/cb'], ...overrides })).toThrow(
      /react-native-app-auth cannot register the "https?" scheme/
    );
  });

  it.each([' com.example:/cb', '1example:/cb', 'com_example:/cb', 'com example:/cb', '-example:/cb'])(
    'rejects %j, whose scheme breaks the RFC 3986 grammar',
    redirectUrl => {
      expect(() => plugin({ redirectUrls: [redirectUrl] })).toThrow('is not a valid URL scheme');
    }
  );

  it('rejects a platform scheme that breaks the RFC 3986 grammar', () => {
    expect(() =>
      plugin({ redirectUrls: ['com.example:/cb'], android: { appAuthRedirectScheme: 'com example' } })
    ).toThrow('"com example" is not a valid URL scheme');
  });

  it.each(['com.example+app:/cb', 'a1.b-c+d:/cb'])('accepts the scheme of %j', redirectUrl => {
    expect(() => plugin({ redirectUrls: [redirectUrl] })).not.toThrow();
  });

  it('keeps the scheme from redirectUrls when a platform block leaves it out', async () => {
    const props = { redirectUrls: ['com.example:/cb'], ios: {}, android: {} };
    expect(await iosScheme(props)).toEqual(['com.example']);
    expect(await androidGradle(props)).toContain("manifestPlaceholders.appAuthRedirectScheme = 'com.example'");
  });

  it('lets a platform block override the scheme for that platform only', async () => {
    const props = { redirectUrls: ['com.example:/cb'], android: { appAuthRedirectScheme: 'com.example.android' } };
    expect(await iosScheme(props)).toEqual(['com.example']);
    expect(await androidGradle(props)).toContain("manifestPlaceholders.appAuthRedirectScheme = 'com.example.android'");
  });

  it('fails when a platform has no scheme from either source', () => {
    expect(() => plugin({ android: { appAuthRedirectScheme: 'com.example' } })).toThrow(
      'react-native-app-auth needs a scheme in the first entry of redirectUrls'
    );
  });

  it('warns on an upper-case scheme, which Android matches case-sensitively', () => {
    const warn = jest.spyOn(WarningAggregator, 'addWarningAndroid').mockImplementation(() => {});
    try {
      plugin({ redirectUrls: ['Com.Example:/cb'] });
      expect(warn).toHaveBeenCalledWith(
        'react-native-app-auth',
        expect.stringContaining('"Com.Example" has upper-case letters')
      );
      warn.mockClear();
      plugin({ redirectUrls: ['com.example:/cb'] });
      expect(warn).not.toHaveBeenCalled();
    } finally {
      warn.mockRestore();
    }
  });
});
