import withAppAuth, { getRedirectUrlScheme } from '../index';

describe('getRedirectUrlScheme', () => {
  it('extracts a scheme from single-slash AppAuth redirect URLs', () => {
    expect(getRedirectUrlScheme('io.identityserver.demo:/oauthredirect')).toBe('io.identityserver.demo');
  });

  it('extracts a scheme from double-slash redirect URLs', () => {
    expect(getRedirectUrlScheme('rnaa-demo://oauthredirect')).toBe('rnaa-demo');
  });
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
