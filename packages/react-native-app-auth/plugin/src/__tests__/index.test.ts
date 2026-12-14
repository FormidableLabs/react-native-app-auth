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

  it('skips a later http or https redirect URL, which needs the manual App Links setup', () => {
    expect(() =>
      withAppAuth(config(), { redirectUrls: ['com.example.app:/oauth', 'https://app.example.com/callback'] })
    ).not.toThrow();
  });

  it.each(['com example:/cb', ':/cb', ''])('refuses the later redirect URL %j, which has no valid scheme', redirectUrl => {
    expect(() => withAppAuth(config(), { redirectUrls: ['com.example.app:/oauth', redirectUrl] })).toThrow(
      'react-native-app-auth config plugin: redirectUrls entry'
    );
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

  const REDIRECT_ACTIVITY = 'com.rnappauth.RNAppAuthRedirectActivity';
  const templateManifest = () => ({
    manifest: {
      $: { 'xmlns:android': 'http://schemas.android.com/apk/res/android' },
      application: [{ $: { 'android:name': '.MainApplication' }, activity: [{ $: { 'android:name': '.MainActivity' } }] }],
    },
  });

  const androidManifest = async (props: unknown, manifest: any = templateManifest()): Promise<any> => {
    const result = await plugin(props).mods!.android!.manifest!({
      ...config(),
      modResults: manifest,
      modRequest: { projectRoot: __dirname, platformProjectRoot: __dirname, platform: 'android', modName: 'manifest' },
    } as any);
    return result.modResults;
  };
  const redirectActivities = (manifest: any) =>
    manifest.manifest.application[0].activity.filter((activity: any) => activity.$['android:name'] === REDIRECT_ACTIVITY);
  const schemesOf = (activity: any): string[] =>
    activity['intent-filter'].flatMap((filter: any) => filter.data.map((data: any) => data.$['android:scheme']));

  it('registers the scheme of every redirect URL on iOS', async () => {
    const props = { redirectUrls: ['com.example:/cb', 'com.example.second:/cb', 'com.example:/other'] };
    expect(await iosScheme(props)).toEqual(['com.example', 'com.example.second']);
  });

  it('reads a bare scheme the same way in every position of redirectUrls', async () => {
    expect(await iosScheme({ redirectUrls: ['oauthredirect'] })).toEqual(['oauthredirect']);
    expect(await iosScheme({ redirectUrls: ['com.example:/cb', 'oauthredirect'] })).toEqual(['com.example', 'oauthredirect']);
  });

  it('registers the later schemes on Android as an intent filter of the redirect activity', async () => {
    const props = { redirectUrls: ['com.example:/cb', 'com.example.second:/cb', 'com.example.third:/cb'] };
    expect(await androidGradle(props)).toContain("manifestPlaceholders.appAuthRedirectScheme = 'com.example'");
    const manifest = await androidManifest(props);
    const [activity] = redirectActivities(manifest);
    expect(redirectActivities(manifest)).toHaveLength(1);
    expect(activity.$['android:exported']).toBe('true');
    expect(activity['meta-data']).toEqual([{ $: { 'android:name': 'com.rnappauth.expo-plugin', 'android:value': 'true' } }]);
    expect(schemesOf(activity)).toEqual(['com.example.second', 'com.example.third']);
    expect(activity['intent-filter'][0].action[0].$['android:name']).toBe('android.intent.action.VIEW');
    expect(activity['intent-filter'][0].category.map((c: any) => c.$['android:name'])).toEqual([
      'android.intent.category.DEFAULT',
      'android.intent.category.BROWSABLE',
    ]);
  });

  it('gives the same manifest when it runs on its own output, and drops its entry when the later URLs go', async () => {
    const props = { redirectUrls: ['com.example:/cb', 'com.example.second:/cb'] };
    const once = await androidManifest(props);
    const twice = await androidManifest(props, JSON.parse(JSON.stringify(once)));
    expect(twice).toEqual(once);
    const fewer = await androidManifest({ redirectUrls: ['com.example:/cb'] }, JSON.parse(JSON.stringify(once)));
    expect(fewer).toEqual(templateManifest());
  });

  it('adds nothing to the manifest for one scheme, or for a later URL with the same scheme', async () => {
    expect(await androidManifest({ redirectUrls: ['com.example:/cb'] })).toEqual(templateManifest());
    expect(await androidManifest({ redirectUrls: ['com.example:/cb', 'com.example:/other'] })).toEqual(templateManifest());
    expect(await androidManifest({ redirectUrls: ['com.example:/cb', 'https://app.example.com/cb'] })).toEqual(
      templateManifest()
    );
  });

  it('leaves a redirect activity the app declares itself, and warns about the schemes it did not add', async () => {
    const warn = jest.spyOn(WarningAggregator, 'addWarningAndroid').mockImplementation(() => {});
    try {
      const manifest = templateManifest() as any;
      const own = { $: { 'android:name': REDIRECT_ACTIVITY, 'android:exported': 'true', 'tools:node': 'replace' } };
      manifest.manifest.application[0].activity.push(own);
      const result = await androidManifest({ redirectUrls: ['com.example:/cb', 'com.example.second:/cb'] }, manifest);
      expect(redirectActivities(result)).toEqual([own]);
      expect(warn).toHaveBeenCalledWith('react-native-app-auth', expect.stringContaining('com.example.second'));
    } finally {
      warn.mockRestore();
    }
  });

  it('leaves an app declaration in the shape the plugin writes, with one scheme or several', async () => {
    const warn = jest.spyOn(WarningAggregator, 'addWarningAndroid').mockImplementation(() => {});
    try {
      const own = {
        $: { 'android:name': REDIRECT_ACTIVITY, 'android:exported': 'true' },
        'intent-filter': [
          {
            action: [{ $: { 'android:name': 'android.intent.action.VIEW' } }],
            category: [
              { $: { 'android:name': 'android.intent.category.DEFAULT' } },
              { $: { 'android:name': 'android.intent.category.BROWSABLE' } },
            ],
            data: [{ $: { 'android:scheme': 'com.example.app-owned' } }],
          },
        ],
      };
      for (const redirectUrls of [['com.example:/cb'], ['com.example:/cb', 'com.example.second:/cb']]) {
        const manifest = templateManifest() as any;
        manifest.manifest.application[0].activity.push(JSON.parse(JSON.stringify(own)));
        const result = await androidManifest({ redirectUrls }, manifest);
        expect(redirectActivities(result)).toEqual([own]);
      }
    } finally {
      warn.mockRestore();
    }
  });

  it('lets a platform scheme replace the scheme of the first redirect URL only', async () => {
    const props = {
      redirectUrls: ['com.example:/cb', 'com.example.second:/cb'],
      ios: { urlScheme: 'com.example.ios' },
      android: { appAuthRedirectScheme: 'com.example.android' },
    };
    expect(await iosScheme(props)).toEqual(['com.example.ios', 'com.example.second']);
    expect(await androidGradle(props)).toContain("manifestPlaceholders.appAuthRedirectScheme = 'com.example.android'");
    expect(schemesOf(redirectActivities(await androidManifest(props))[0])).toEqual(['com.example.second']);
  });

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
