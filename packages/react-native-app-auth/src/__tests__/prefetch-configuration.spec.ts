import { TurboModuleRegistry } from 'react-native';
import type { PlatformOSType } from 'react-native';
import { prefetchConfiguration } from '../index';
import type { AuthConfiguration } from '../types';
import { setPlatform, unchecked } from './helpers';

jest.mock('react-native', () => {
  const RNAppAuth = { prefetchConfiguration: jest.fn() };
  return {
    TurboModuleRegistry: { get: (name: string) => (name === 'RNAppAuth' ? RNAppAuth : null) },
    Platform: { OS: 'android' },
  };
});

describe('prefetchConfiguration', () => {
  const nativePrefetch = (TurboModuleRegistry.get('RNAppAuth') as unknown as Record<string, jest.Mock>)
    .prefetchConfiguration!;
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
    const warn = jest.spyOn(console, 'warn').mockImplementation(() => {});
    try {
      await expect(prefetchConfiguration(config)).resolves.toBe(false);
    } finally {
      warn.mockRestore();
    }
  });

  describe('when the native prefetch rejects', () => {
    const globals = globalThis as { __DEV__?: boolean };
    const dev = globals.__DEV__;
    let warn: jest.SpyInstance;

    beforeEach(() => {
      warn = jest.spyOn(console, 'warn').mockImplementation(() => {});
    });

    afterEach(() => {
      warn.mockRestore();
      globals.__DEV__ = dev;
    });

    it('warns in development builds with the native error', async () => {
      globals.__DEV__ = true;
      const error = Object.assign(new Error('Failed to fetch configuration'), {
        code: 'service_configuration_fetch_error',
      });
      nativePrefetch.mockRejectedValue(error);
      await expect(prefetchConfiguration(config)).resolves.toBe(false);
      expect(warn).toHaveBeenCalledTimes(1);
      expect(warn).toHaveBeenCalledWith('react-native-app-auth: prefetchConfiguration failed', error);
    });

    it('stays silent in production builds', async () => {
      globals.__DEV__ = false;
      nativePrefetch.mockRejectedValue(new Error('Failed to fetch configuration'));
      await expect(prefetchConfiguration(config)).resolves.toBe(false);
      expect(warn).not.toHaveBeenCalled();
    });

    it('does not warn when it resolves', async () => {
      globals.__DEV__ = true;
      nativePrefetch.mockResolvedValue(true);
      await expect(prefetchConfiguration(config)).resolves.toBe(true);
      expect(warn).not.toHaveBeenCalled();
    });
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
    'resolves false on %s without calling native, as 9.x did nothing there',
    async platform => {
      setPlatform(platform);
      await expect(prefetchConfiguration(config)).resolves.toBe(false);
      expect(nativePrefetch).not.toHaveBeenCalled();
    }
  );

  it.each<PlatformOSType>(['ios', 'web'])(
    'rejects an invalid configuration on %s too, so it is found before Android',
    async platform => {
      setPlatform(platform);
      await expect(prefetchConfiguration(unchecked({ ...config, clientId: 7 }))).rejects.toMatchObject(
        { code: 'configuration_error', message: 'Config error: clientId must be a string' }
      );
      expect(nativePrefetch).not.toHaveBeenCalled();
    }
  );
});
