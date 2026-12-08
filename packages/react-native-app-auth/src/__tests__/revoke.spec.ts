import { TurboModuleRegistry } from 'react-native';
import type { PlatformOSType } from 'react-native';
import { revoke } from '../index';
import type { BaseAuthConfiguration } from '../types';
import { setPlatform, unchecked } from './helpers';

// The native core sends the request (no redirect followed); JS checks the input and builds it.
jest.mock('react-native', () => {
  const RNAppAuth = { revoke: jest.fn() };
  return {
    TurboModuleRegistry: { get: (name: string) => (name === 'RNAppAuth' ? RNAppAuth : null) },
    Platform: { OS: 'ios' },
  };
});

const nativeRevoke = (TurboModuleRegistry.get('RNAppAuth') as unknown as { revoke: jest.Mock })
  .revoke;

describe('revoke', () => {
  const endpoint = 'https://fixture.example/revoke';
  // Only the revocation endpoint is set; the public type also requires the other two endpoints.
  const config: BaseAuthConfiguration = unchecked({
    clientId: 'fixture-client',
    serviceConfiguration: { revocationEndpoint: endpoint },
  });

  beforeEach(() => {
    nativeRevoke.mockReset();
    nativeRevoke.mockResolvedValue(null);
    setPlatform('ios');
  });

  describe.each<PlatformOSType>(['ios', 'android'])('on %s', platform => {
    beforeEach(() => setPlatform(platform));

    it('sends the explicit endpoint to native and resolves nothing', async () => {
      await expect(
        revoke({ ...config, issuer: 'https://fixture.example' }, { tokenToRevoke: 'fixture-token' })
      ).resolves.toBeUndefined();
      expect(nativeRevoke.mock.calls).toStrictEqual([
        [
          {
            revocationEndpoint: endpoint,
            clientId: 'fixture-client',
            tokenToRevoke: 'fixture-token',
            sendClientId: false,
            includeBasicAuth: false,
            dangerouslyAllowInsecureHttpRequests: false,
            connectionTimeoutSeconds: 15,
          },
        ],
      ]);
    });

    it('sends the issuer when no endpoint is configured, for native discovery', async () => {
      await revoke(
        { clientId: config.clientId, issuer: 'https://fixture.example' },
        { tokenToRevoke: 'fixture-token' }
      );
      expect(nativeRevoke.mock.calls).toStrictEqual([
        [
          {
            issuer: 'https://fixture.example',
            clientId: 'fixture-client',
            tokenToRevoke: 'fixture-token',
            sendClientId: false,
            includeBasicAuth: false,
            dangerouslyAllowInsecureHttpRequests: false,
            connectionTimeoutSeconds: 15,
          },
        ],
      ]);
    });
  });

  it('sends the client secret only with includeBasicAuth', async () => {
    await revoke(
      { ...config, clientSecret: 'fixture-secret' },
      { tokenToRevoke: 'fixture-token', includeBasicAuth: true, sendClientId: true }
    );
    await revoke({ ...config, clientSecret: 'fixture-secret' }, { tokenToRevoke: 'fixture-token' });
    expect(nativeRevoke.mock.calls.map(([request]) => request)).toStrictEqual([
      expect.objectContaining({
        clientSecret: 'fixture-secret',
        includeBasicAuth: true,
        sendClientId: true,
      }),
      expect.not.objectContaining({ clientSecret: expect.anything() }),
    ]);
  });

  it.each([
    [undefined, 15],
    [null, 15],
    [2.5, 2.5],
  ])('sends connectionTimeoutSeconds %p as %p on both platforms', async (timeout, sent) => {
    for (const platform of ['ios', 'android'] as const) {
      setPlatform(platform);
      await revoke(unchecked({ ...config, connectionTimeoutSeconds: timeout }), {
        tokenToRevoke: 'fixture-token',
      });
    }
    expect(nativeRevoke.mock.calls.map(([request]) => request.connectionTimeoutSeconds)).toStrictEqual([
      sent,
      sent,
    ]);
  });

  it('passes a native rejection through with its code and nativeError', async () => {
    nativeRevoke.mockRejectedValueOnce(
      Object.assign(new Error('Token revocation request failed'), {
        code: 'revoke_failed',
        userInfo: { nativeError: 'Could not connect to the server.' },
      })
    );
    const rejection = await revoke(config, { tokenToRevoke: 'fixture-token' }).catch(
      (error: unknown) => error
    );
    expect(rejection).toBeInstanceOf(Error);
    expect(rejection).toMatchObject({
      code: 'revoke_failed',
      message: 'Token revocation request failed',
      nativeError: 'Could not connect to the server.',
    });
    expect(rejection).not.toHaveProperty('cause');
  });

  it.each([
    ['no clientSecret', undefined],
    ['a clientSecret that is not a string', 7],
  ])('rejects includeBasicAuth with %s without calling native', async (_, clientSecret) => {
    const call = revoke(unchecked({ ...config, clientSecret }), {
      tokenToRevoke: 'fixture-token',
      includeBasicAuth: true,
    });
    await expect(call).rejects.toThrow('Config error: includeBasicAuth needs a clientSecret string');
    expect(nativeRevoke).not.toHaveBeenCalled();
  });

  it('rejects an empty revocationEndpoint without an issuer as configuration_error', async () => {
    await expect(
      revoke(
        unchecked({ clientId: 'fixture-client', serviceConfiguration: { revocationEndpoint: '' } }),
        { tokenToRevoke: 'fixture-token' }
      )
    ).rejects.toMatchObject({
      code: 'configuration_error',
      message: 'Config error: you must provide either an issuer or a revocation endpoint',
    });
    expect(nativeRevoke).not.toHaveBeenCalled();
  });

  it.each([0, -1, NaN, '5'])(
    'rejects connectionTimeoutSeconds %p without calling native',
    async connectionTimeoutSeconds => {
      await expect(
        revoke(unchecked({ ...config, connectionTimeoutSeconds }), { tokenToRevoke: 'fixture-token' })
      ).rejects.toMatchObject({ code: 'configuration_error' });
      expect(nativeRevoke).not.toHaveBeenCalled();
    }
  );

  it('rejects a missing token without calling native', async () => {
    await expect(revoke(config, unchecked({}))).rejects.toThrow('Please include the token to revoke');
    expect(nativeRevoke).not.toHaveBeenCalled();
  });

  it('rejects a missing issuer and endpoint without calling native', async () => {
    await expect(
      revoke(unchecked({ clientId: config.clientId }), { tokenToRevoke: 'fixture-token' })
    ).rejects.toThrow('revocation endpoint');
    expect(nativeRevoke).not.toHaveBeenCalled();
  });

  // JS checks the URLs it knows; native refuses a discovered http endpoint with revoke_failed.
  describe('the https rule, as for the native calls', () => {
    const insecureMessage =
      'Only https connections are permitted; set dangerouslyAllowInsecureHttpRequests to allow http';

    it.each(['http://fixture.example/revoke', 'HTTP://fixture.example/revoke'])(
      'rejects the configured endpoint %s without calling native',
      async revocationEndpoint => {
        const call = revoke(
          unchecked({ ...config, serviceConfiguration: { revocationEndpoint }, clientSecret: 's' }),
          { tokenToRevoke: 'fixture-token', includeBasicAuth: true }
        );
        await expect(call).rejects.toMatchObject({ code: 'configuration_error', message: insecureMessage });
        expect(nativeRevoke).not.toHaveBeenCalled();
      }
    );

    it('rejects an http issuer without calling native', async () => {
      const call = revoke(
        { clientId: config.clientId, issuer: 'http://fixture.example' },
        { tokenToRevoke: 'fixture-token' }
      );
      await expect(call).rejects.toMatchObject({ code: 'configuration_error', message: insecureMessage });
      expect(nativeRevoke).not.toHaveBeenCalled();
    });

    it.each(['ftp://fixture.example/revoke', 'file:///revoke', 'fixture.example/revoke'])(
      'rejects the endpoint %s even with dangerouslyAllowInsecureHttpRequests',
      async revocationEndpoint => {
        const call = revoke(
          unchecked({ ...config, serviceConfiguration: { revocationEndpoint }, dangerouslyAllowInsecureHttpRequests: true }),
          { tokenToRevoke: 'fixture-token' }
        );
        await expect(call).rejects.toMatchObject({
          code: 'configuration_error',
          message: 'Only http and https connections are permitted',
        });
        expect(nativeRevoke).not.toHaveBeenCalled();
      }
    );

    it('allows an http issuer and endpoint with dangerouslyAllowInsecureHttpRequests', async () => {
      await revoke(
        { clientId: config.clientId, issuer: 'http://fixture.example', dangerouslyAllowInsecureHttpRequests: true },
        { tokenToRevoke: 'fixture-token' }
      );
      await revoke(
        unchecked({ ...config, serviceConfiguration: { revocationEndpoint: 'http://fixture.example/revoke' }, dangerouslyAllowInsecureHttpRequests: true }),
        { tokenToRevoke: 'fixture-token' }
      );
      expect(nativeRevoke.mock.calls.map(([request]) => [request.issuer, request.revocationEndpoint])).toStrictEqual([
        ['http://fixture.example', undefined],
        [undefined, 'http://fixture.example/revoke'],
      ]);
      expect(nativeRevoke.mock.calls.every(([request]) => request.dangerouslyAllowInsecureHttpRequests)).toBe(true);
    });

    it('ignores an http issuer when the endpoint is configured, and sends only the endpoint', async () => {
      await revoke({ ...config, issuer: 'http://fixture.example' }, { tokenToRevoke: 'fixture-token' });
      expect(nativeRevoke.mock.calls[0][0]).toMatchObject({ revocationEndpoint: endpoint });
      expect(nativeRevoke.mock.calls[0][0]).not.toHaveProperty('issuer');
    });

    it('accepts an https scheme in any case', async () => {
      const upper = 'HTTPS://fixture.example/revoke';
      await revoke(unchecked({ ...config, serviceConfiguration: { revocationEndpoint: upper } }), { tokenToRevoke: 't' });
      expect(nativeRevoke.mock.calls[0][0]).toMatchObject({ revocationEndpoint: upper });
    });
  });
});
