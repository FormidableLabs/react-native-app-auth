import { NativeModules, Platform } from 'react-native';
import type { PlatformOSType } from 'react-native';
import { prefetchConfiguration } from '../index';
import type { AuthConfiguration } from '../types';

jest.mock('react-native', () => ({
  NativeModules: { RNAppAuth: { prefetchConfiguration: jest.fn() } },
  Platform: { OS: 'android' },
}));
jest.mock('react-native-base64', () => ({ encode: jest.fn() }));

// The runtime checks are under test, so these inputs break the types on purpose.
const unchecked = <T>(value: unknown): T => value as T;
const setPlatform = (os: PlatformOSType) => {
  (Platform as { OS: PlatformOSType }).OS = os;
};

describe('prefetchConfiguration', () => {
  const nativePrefetch: jest.Mock = NativeModules.RNAppAuth.prefetchConfiguration;
  const config: AuthConfiguration = {
    issuer: 'https://fixture.example',
    clientId: 'fixture-client',
    redirectUrl: 'com.fixture:/callback',
    scopes: ['openid'],
  };

  beforeEach(() => {
    setPlatform('android');
    nativePrefetch.mockReset();
  });

  it('resolves true on Android once the native prefetch resolves', async () => {
    nativePrefetch.mockResolvedValue(undefined);
    await expect(prefetchConfiguration(config)).resolves.toBe(true);
    expect(nativePrefetch).toHaveBeenCalledTimes(1);
  });

  it('resolves false on Android when the native prefetch rejects', async () => {
    nativePrefetch.mockRejectedValue(new Error('Fixture discovery failure'));
    await expect(prefetchConfiguration(config)).resolves.toBe(false);
  });

  it('waits for the native prefetch to settle', async () => {
    let settle: (value?: unknown) => void = () => {};
    nativePrefetch.mockReturnValue(new Promise(resolve => (settle = resolve)));
    let result: boolean | undefined;
    const pending = prefetchConfiguration(config).then(value => (result = value));

    await Promise.resolve();
    expect(result).toBeUndefined();

    settle();
    await pending;
    expect(result).toBe(true);
  });

  it('rejects, as in 9.x, when the native call throws instead of returning a promise', async () => {
    const error = new Error('Fixture missing native module');
    nativePrefetch.mockImplementation(() => {
      throw error;
    });
    await expect(prefetchConfiguration(config)).rejects.toBe(error);
  });

  it('rejects an invalid configuration on Android before calling native', async () => {
    await expect(prefetchConfiguration(unchecked({ ...config, clientId: 7 }))).rejects.toThrow(
      'Config error: clientId must be a string'
    );
    expect(nativePrefetch).not.toHaveBeenCalled();
  });

  it.each<PlatformOSType>(['ios', 'web'])(
    'resolves false on %s without validating or calling native, as 9.x did nothing there',
    async platform => {
      setPlatform(platform);
      await expect(prefetchConfiguration(unchecked({ ...config, clientId: 7 }))).resolves.toBe(
        false
      );
      expect(nativePrefetch).not.toHaveBeenCalled();
    }
  );
});
