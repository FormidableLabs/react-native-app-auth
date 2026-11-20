import { TurboModuleRegistry } from 'react-native';
import type { PlatformOSType } from 'react-native';
import * as api from '../index';
import { setPlatform, unchecked } from './helpers';

jest.mock('react-native', () => {
  const RNAppAuth = {
    prefetchConfiguration: jest.fn(),
    registerClient: jest.fn(),
    authorize: jest.fn(),
    resumePendingAuthorize: jest.fn(),
    refresh: jest.fn(),
    logout: jest.fn(),
    cancel: jest.fn(),
  };
  return {
    TurboModuleRegistry: { get: (name: string) => (name === 'RNAppAuth' ? RNAppAuth : null) },
    Platform: { OS: 'ios' },
  };
});

const nativeModule = TurboModuleRegistry.get('RNAppAuth') as unknown as Record<string, jest.Mock>;
const publicApi = api as unknown as Record<string, (...args: unknown[]) => unknown>;

const config = {
  issuer: 'https://fixture.example',
  clientId: 'fixture-client',
  redirectUrl: 'fixture.app:/callback',
  scopes: ['openid'],
};

type Case = [method: string, why: string, args: unknown[], message: string];

// One bad input per check each call runs, and a missing configuration for each argument.
const cases: Case[] = [
  ['authorize', 'a non-string clientId', [{ ...config, clientId: 7 }], 'Config error: clientId must be a string'],
  ['authorize', 'no issuer or endpoints', [{ ...config, issuer: undefined }], 'Config error: you must provide either an issuer or a service endpoints'],
  ['authorize', 'a reserved parameter', [{ ...config, additionalParameters: { scope: 'x' } }], 'Config error: additionalParameters cannot set "scope"'],
  ['authorize', 'no configuration', [], 'Config error: the configuration must be an object'],
  ['register', 'a non-array redirectUrls', [{ ...config, redirectUrls: 'x' }], 'Config error: redirectUrls must be an Array of strings'],
  ['register', 'a bad header name', [{ ...config, redirectUrls: ['x'], additionalHeaders: { 'a b': 'c' } }], 'Config error: header names must be HTTP tokens'],
  ['register', 'no configuration', [null], 'Config error: the configuration must be an object'],
  ['refresh', 'no refresh token', [config, { refreshToken: '' }], 'Please pass in a refresh token'],
  ['refresh', 'a zero timeout', [{ ...config, connectionTimeoutSeconds: 0 }, { refreshToken: 't' }], 'Config error: connectionTimeoutSeconds must be a finite number greater than 0'],
  ['refresh', 'no refresh configuration', [config], 'Config error: the refresh configuration must be an object'],
  ['logout', 'no ID token', [config, { postLogoutRedirectUrl: 'x' }], 'Please pass in the ID token'],
  ['logout', 'no logout configuration', [config], 'Config error: the logout configuration must be an object'],
  ['revoke', 'no token', [config, { tokenToRevoke: '' }], 'Please include the token to revoke'],
  ['revoke', 'Basic auth without a secret', [config, { tokenToRevoke: 't', includeBasicAuth: true }], 'Config error: includeBasicAuth needs a clientSecret string'],
  ['revoke', 'no configuration', [], 'Config error: the configuration must be an object'],
  ['revoke', 'no revoke configuration', [config], 'Config error: the revoke configuration must be an object'],
];

// These two return before validation on iOS, so they are checked on Android.
const androidCases: Case[] = [
  ['prefetchConfiguration', 'a non-string redirectUrl', [{ ...config, redirectUrl: 7 }], 'Config error: redirectUrl must be a string'],
  ['prefetchConfiguration', 'no configuration', [], 'Config error: the configuration must be an object'],
  ['resumePendingAuthorize', 'a string timeout', [{ connectionTimeoutSeconds: '5' }], 'Config error: connectionTimeoutSeconds must be a number'],
  ['resumePendingAuthorize', 'a null configuration', [null], 'Config error: the configuration must be an object'],
];

const rows = (platforms: PlatformOSType[], list: Case[]) =>
  platforms.flatMap(platform => list.map(([method, why, args, message]) => ({ platform, method, why, args, message })));

describe('a configuration error', () => {
  const originalFetch = global.fetch;

  beforeEach(() => {
    global.fetch = jest.fn();
    for (const mock of Object.values(nativeModule)) {
      mock.mockReset();
      mock.mockResolvedValue(null);
    }
  });

  afterAll(() => {
    global.fetch = originalFetch;
  });

  it.each([...rows(['ios', 'android'], cases), ...rows(['android'], androidCases)])(
    '$method on $platform with $why rejects with configuration_error and calls nothing',
    async ({ platform, method, args, message }) => {
      setPlatform(platform);
      let result: unknown;
      expect(() => {
        result = publicApi[method]!(...unchecked<unknown[]>(args));
      }).not.toThrow();
      expect(result).toBeInstanceOf(Promise);

      const error = await (result as Promise<unknown>).then(
        () => undefined,
        (reason: unknown) => reason
      );
      expect(error).toBeInstanceOf(Error);
      expect(error).toMatchObject({ code: 'configuration_error' });
      expect((error as Error).message.startsWith(message)).toBe(true);
      expect(api.isAppAuthError(error)).toBe(true);

      expect(Object.values(nativeModule).filter(mock => mock.mock.calls.length > 0)).toStrictEqual([]);
      expect(global.fetch).not.toHaveBeenCalled();
    }
  );
});
