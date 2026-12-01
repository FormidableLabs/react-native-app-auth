import { TurboModuleRegistry } from 'react-native';
import { resumePendingAuthorize } from '../index';
import { setPlatform, unchecked } from './helpers';

jest.mock('react-native', () => {
  const RNAppAuth = { resumePendingAuthorize: jest.fn() };
  return {
    TurboModuleRegistry: { get: (name: string) => (name === 'RNAppAuth' ? RNAppAuth : null) },
    Platform: { OS: 'android' },
  };
});

describe('resumePendingAuthorize', () => {
  const nativeResume = (TurboModuleRegistry.get('RNAppAuth') as unknown as Record<string, jest.Mock>)
    .resumePendingAuthorize!;

  beforeEach(() => {
    setPlatform('android');
    nativeResume.mockReset();
    nativeResume.mockResolvedValue(null);
  });

  it('supports an unconditional startup call with the Android defaults', async () => {
    await expect(resumePendingAuthorize()).resolves.toBeNull();
    // The 15 s timeout default is applied natively (RequestParser), so no timeout is sent.
    expect(nativeResume).toHaveBeenCalledWith({
      dangerouslyAllowInsecureHttpRequests: false,
      clientAuthMethod: 'basic',
      skipCodeExchange: false,
    });
  });

  it('preserves client authentication, exchange mode and transport options', async () => {
    const parameters = { audience: 'api', prompt: 'login' };
    const headers = { token: { 'X-Client': 'demo' } };
    await resumePendingAuthorize({
      additionalParameters: parameters,
      clientSecret: 'fixture-secret',
      clientAuthMethod: 'post',
      skipCodeExchange: true,
      customHeaders: headers,
      dangerouslyAllowInsecureHttpRequests: true,
      connectionTimeoutSeconds: 5,
    });
    expect(nativeResume).toHaveBeenCalledWith({
      customHeaders: headers,
      connectionTimeoutSeconds: 5,
      dangerouslyAllowInsecureHttpRequests: true,
      additionalParameters: parameters,
      clientSecret: 'fixture-secret',
      clientAuthMethod: 'post',
      skipCodeExchange: true,
    });
  });

  it('returns a recovered result unchanged', async () => {
    const result = { authorizationCode: 'fixture-code', codeVerifier: 'fixture-verifier' };
    nativeResume.mockResolvedValue(result);
    await expect(resumePendingAuthorize({ skipCodeExchange: true })).resolves.toBe(result);
  });

  it('never calls the Android bridge on iOS', async () => {
    setPlatform('ios');
    await expect(resumePendingAuthorize()).resolves.toBeNull();
    expect(nativeResume).not.toHaveBeenCalled();
  });

  it('rejects an invalid configuration on iOS too, so it is found before Android', async () => {
    setPlatform('ios');
    await expect(
      resumePendingAuthorize(unchecked({ connectionTimeoutSeconds: '5' }))
    ).rejects.toMatchObject({ code: 'configuration_error' });
    expect(nativeResume).not.toHaveBeenCalled();
  });

  it('validates transport options before claiming the native result', async () => {
    await expect(
      resumePendingAuthorize(unchecked({ customHeaders: { unknown: {} } }))
    ).rejects.toMatchObject({ code: 'configuration_error' });
    await expect(
      resumePendingAuthorize(unchecked({ additionalHeaders: { 'X-Ok': 7 } }))
    ).rejects.toMatchObject({ code: 'configuration_error' });
    await expect(
      resumePendingAuthorize(unchecked({ connectionTimeoutSeconds: '5' }))
    ).rejects.toMatchObject({ code: 'configuration_error' });
    expect(nativeResume).not.toHaveBeenCalled();
  });

  it('sends additionalHeaders for the code exchange, as authorize does', async () => {
    await resumePendingAuthorize({ additionalHeaders: { 'X-Every-Request': 'e' } });
    expect(nativeResume).toHaveBeenCalledWith(
      expect.objectContaining({ additionalHeaders: { 'X-Every-Request': 'e' } })
    );
  });

  it('preserves the native error normalization used by authorize', async () => {
    const error = { code: 'invalid_grant', userInfo: { nativeError: 'fixture failure' } };
    nativeResume.mockRejectedValue(error);
    await expect(resumePendingAuthorize()).rejects.toMatchObject({
      code: 'invalid_grant', nativeError: 'fixture failure',
    });
  });
});
