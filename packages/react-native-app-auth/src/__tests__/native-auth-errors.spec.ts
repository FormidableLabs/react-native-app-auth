import { TurboModuleRegistry } from 'react-native';
import type { PlatformOSType } from 'react-native';
import { register, refresh, logout } from '../index';
import { setPlatform, unchecked } from './helpers';

jest.mock('react-native', () => {
  const RNAppAuth = { registerClient: jest.fn(), refresh: jest.fn(), logout: jest.fn() };
  return {
    TurboModuleRegistry: { get: (name: string) => (name === 'RNAppAuth' ? RNAppAuth : null) },
    Platform: { OS: 'ios' },
  };
});

const nativeModule = TurboModuleRegistry.get('RNAppAuth') as unknown as Record<string, jest.Mock>;
// `register` is `registerClient` in the TurboModule spec.
const nativeMethod = { register: 'registerClient', refresh: 'refresh', logout: 'logout' } as const;

const config = {
  issuer: 'https://fixture.example',
  clientId: 'fixture-client',
  redirectUrl: 'com.fixture:/callback',
};
const operations: Array<['register' | 'refresh' | 'logout', () => Promise<unknown>]> = [
  ['register', () => register({ ...config, redirectUrls: [config.redirectUrl] })],
  // `refresh` types require scopes; the runtime does not, and these cases leave them out.
  ['refresh', () => refresh(unchecked(config), { refreshToken: 'fixture-refresh-token' })],
  [
    'logout',
    () =>
      logout(config, { idToken: 'fixture-id-token', postLogoutRedirectUrl: config.redirectUrl }),
  ],
];

describe.each<PlatformOSType>(['ios', 'android'])('native authentication errors on %s', platform => {
  beforeEach(() => {
    setPlatform(platform);
    jest.clearAllMocks();
  });

  describe.each(operations)('%s', (method, invoke) => {
    it('preserves the original error, code and message while exposing native details', async () => {
      const error: Error & { code?: string; userInfo?: { nativeError: string } } = new Error(
        'Fixture authentication failure'
      );
      error.code = 'fixture_auth_error';
      error.userInfo = { nativeError: 'Fixture native detail' };
      nativeModule[nativeMethod[method]]!.mockRejectedValueOnce(error);
      await expect(invoke()).rejects.toBe(error);
      expect(error).toMatchObject({
        code: 'fixture_auth_error',
        message: 'Fixture authentication failure',
        nativeError: 'Fixture native detail',
      });
    });

    it('preserves native details already exposed at the top level', async () => {
      const error = {
        code: 'fixture_auth_error',
        nativeError: 'Original detail',
        userInfo: { nativeError: 'Other detail' },
      };
      nativeModule[nativeMethod[method]]!.mockRejectedValueOnce(error);
      await expect(invoke()).rejects.toBe(error);
      expect(error.nativeError).toBe('Original detail');
    });

    it('preserves ordinary errors without adding native details', async () => {
      const error = new Error('Fixture failure without native metadata');
      nativeModule[nativeMethod[method]]!.mockRejectedValueOnce(error);
      await expect(invoke()).rejects.toBe(error);
      expect(error).not.toHaveProperty('nativeError');
    });
  });
});
