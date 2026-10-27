import { TurboModuleRegistry } from 'react-native';
import type { PlatformOSType } from 'react-native';
import {
  authorize,
  cancel,
  logout,
  prefetchConfiguration,
  refresh,
  register,
  resumePendingAuthorize,
} from '../index';
import type { AuthConfiguration } from '../types';
import { setPlatform, unchecked } from './helpers';

// An app that did not link the native module: the registry has no `RNAppAuth`.
jest.mock('react-native', () => ({
  TurboModuleRegistry: { get: jest.fn(() => null) },
  Platform: { OS: 'ios' },
}));

const config: AuthConfiguration = {
  issuer: 'https://fixture.example',
  clientId: 'fixture-client',
  redirectUrl: 'com.fixture:/callback',
  scopes: ['openid'],
};

const thrownBy = (call: () => unknown): unknown => {
  try {
    call();
  } catch (error) {
    return error;
  }
  throw new Error('Expected the call to throw');
};

const linkingError = {
  code: 'configuration_error',
  message: expect.stringContaining(
    "The package 'react-native-app-auth' doesn't seem to be linked."
  ),
};

describe('without the native module', () => {
  it('imports the package without throwing', () => {
    jest.isolateModules(() => {
      expect(() => require('../index')).not.toThrow();
    });
    expect(TurboModuleRegistry.get).toHaveBeenCalledWith('RNAppAuth');
  });

  describe.each<PlatformOSType>(['ios', 'android'])('on %s', platform => {
    beforeEach(() => setPlatform(platform));

    // These calls throw their validation errors synchronously, so the linking error does too.
    it.each<[string, () => unknown]>([
      ['authorize', () => authorize(config)],
      ['register', () => register({ ...config, redirectUrls: [config.redirectUrl] })],
      ['refresh', () => refresh(config, { refreshToken: 'fixture-refresh-token' })],
      [
        'logout',
        () => logout(config, { idToken: 'fixture-id-token', postLogoutRedirectUrl: config.redirectUrl }),
      ],
    ])('%s throws the linking error when called', (_, call) => {
      const error = thrownBy(call);
      expect(error).toBeInstanceOf(Error);
      expect(error).toMatchObject(linkingError);
    });

    it('still reports an invalid configuration first', () => {
      expect(() => authorize(unchecked({ ...config, clientId: 7 }))).toThrow(
        'Config error: clientId must be a string'
      );
    });

    it('names the iOS-only install step only on iOS', () => {
      const { message } = thrownBy(() => authorize(config)) as Error;
      expect(message.includes("pod install")).toBe(platform === 'ios');
      expect(message).toContain('- You rebuilt the app after installing the package');
      expect(message).toContain('- You are not using Expo Go');
    });
  });

  it.each<PlatformOSType>(['ios', 'android'])('cancel throws the linking error on %s', platform => {
    setPlatform(platform);
    expect(thrownBy(() => cancel())).toMatchObject(linkingError);
  });

  it('prefetchConfiguration rejects with the linking error on Android', async () => {
    setPlatform('android');
    await expect(prefetchConfiguration(config)).rejects.toMatchObject(linkingError);
  });

  it('resumePendingAuthorize throws the linking error on Android', () => {
    setPlatform('android');
    expect(thrownBy(() => resumePendingAuthorize())).toMatchObject(linkingError);
  });

  it('prefetchConfiguration and resumePendingAuthorize still resolve in JS on iOS', async () => {
    setPlatform('ios');
    await expect(prefetchConfiguration(config)).resolves.toBe(false);
    await expect(resumePendingAuthorize()).resolves.toBeNull();
  });
});
