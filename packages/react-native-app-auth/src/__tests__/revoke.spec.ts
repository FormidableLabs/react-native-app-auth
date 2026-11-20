import { revoke } from '../index';
import type { BaseAuthConfiguration } from '../types';
import { unchecked } from './helpers';

// revoke runs in JS; the native module is never called.
jest.mock('react-native', () => ({
  TurboModuleRegistry: { get: () => ({}) },
  Platform: { OS: 'ios' },
}));

describe('revoke', () => {
  const endpoint = 'https://fixture.example/revoke';
  // Only the revocation endpoint is set; the public type also requires the other two endpoints.
  const config: BaseAuthConfiguration = unchecked({
    clientId: 'fixture-client',
    serviceConfiguration: { revocationEndpoint: endpoint },
  });
  const response = { status: 200 };
  const originalFetch = global.fetch;
  let fetchMock: jest.Mock;

  beforeEach(() => {
    fetchMock = jest.fn().mockResolvedValue(response);
    global.fetch = fetchMock;
  });

  afterAll(() => {
    global.fetch = originalFetch;
  });

  it('uses an explicit endpoint without discovery and returns the response unchanged', async () => {
    await expect(
      revoke({ ...config, issuer: 'https://fixture.example' }, { tokenToRevoke: 'fixture-token' })
    ).resolves.toBe(response);
    expect(fetch).toHaveBeenCalledTimes(1);
    expect(fetch).toHaveBeenCalledWith(endpoint, {
      method: 'POST',
      headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
      body: 'token=fixture-token',
    });
  });

  it('discovers the endpoint when only an issuer is configured', async () => {
    const json = jest.fn().mockResolvedValue({ revocation_endpoint: endpoint });
    fetchMock.mockResolvedValueOnce({ json });
    await revoke(
      { clientId: config.clientId, issuer: 'https://fixture.example' },
      { tokenToRevoke: 'fixture-token' }
    );
    expect(fetch).toHaveBeenNthCalledWith(
      1,
      'https://fixture.example/.well-known/openid-configuration'
    );
    expect(fetch).toHaveBeenNthCalledWith(
      2,
      endpoint,
      expect.objectContaining({ body: 'token=fixture-token' })
    );
  });

  it('rejects missing discovery metadata without posting the token', async () => {
    fetchMock.mockResolvedValueOnce({ json: jest.fn().mockResolvedValue({}) });
    await expect(
      revoke(
        { clientId: config.clientId, issuer: 'https://fixture.example' },
        { tokenToRevoke: 'fixture-token' }
      )
    ).rejects.toMatchObject({
      code: 'service_configuration_fetch_error',
      message: 'The openid config does not specify a revocation endpoint',
    });
    expect(fetch).toHaveBeenCalledTimes(1);
  });

  it('preserves discovery network failures without posting the token', async () => {
    const error = new Error('Fixture network failure');
    fetchMock.mockRejectedValueOnce(error);
    await expect(
      revoke(
        { clientId: config.clientId, issuer: 'https://fixture.example' },
        { tokenToRevoke: 'fixture-token' }
      )
    ).rejects.toBe(error);
    expect(fetch).toHaveBeenCalledTimes(1);
  });

  it('rejects malformed discovery JSON without posting the token', async () => {
    const error = new SyntaxError('Fixture invalid JSON');
    fetchMock.mockResolvedValueOnce({ json: jest.fn().mockRejectedValue(error) });
    await expect(
      revoke(
        { clientId: config.clientId, issuer: 'https://fixture.example' },
        { tokenToRevoke: 'fixture-token' }
      )
    ).rejects.toBe(error);
    expect(fetch).toHaveBeenCalledTimes(1);
  });

  it('encodes form values so delimiters and Unicode cannot alter the token or client ID', async () => {
    const token = "fixture+token&other=value% !'()~ café";
    const clientId = 'fixture+client&other=value% café';
    await revoke({ ...config, clientId }, { tokenToRevoke: token, sendClientId: true });
    const body = fetchMock.mock.calls[0][1].body;
    expect(body).toBe(
      'token=fixture%2Btoken%26other%3Dvalue%25+%21%27%28%29%7E+caf%C3%A9&client_id=fixture%2Bclient%26other%3Dvalue%25+caf%C3%A9'
    );
    const parameters = new URLSearchParams(body);
    expect([...parameters.keys()]).toEqual(['token', 'client_id']);
    expect(parameters.get('token')).toBe(token);
    expect(parameters.get('client_id')).toBe(clientId);
  });

  it('adds Basic authentication only when requested', async () => {
    await revoke(
      { ...config, clientSecret: 'fixture-secret' },
      { tokenToRevoke: 'fixture-token', includeBasicAuth: true }
    );
    expect(fetch).toHaveBeenCalledWith(
      endpoint,
      expect.objectContaining({
        headers: {
          'Content-Type': 'application/x-www-form-urlencoded',
          Authorization: 'Basic Zml4dHVyZS1jbGllbnQ6Zml4dHVyZS1zZWNyZXQ=',
        },
        body: 'token=fixture-token',
      })
    );

    await revoke({ ...config, clientSecret: 'fixture-secret' }, { tokenToRevoke: 'fixture-token' });
    expect(fetchMock.mock.calls[1][1].headers).toStrictEqual({
      'Content-Type': 'application/x-www-form-urlencoded',
    });
  });

  // As AppAuth builds the token endpoint's header: base64 of the UTF-8 of the form-encoded id and
  // secret joined by a colon (RFC 6749 section 2.3.1).
  it.each([
    [
      'fixture-client',
      'a+b/c=d%e&f g~é',
      'fixture-client:a%2Bb%2Fc%3Dd%25e%26f+g%7E%C3%A9',
      'Zml4dHVyZS1jbGllbnQ6YSUyQmIlMkZjJTNEZCUyNWUlMjZmK2clN0UlQzMlQTk=',
    ],
    [
      'client id*-._',
      'sécret:€😀',
      'client+id*-._:s%C3%A9cret%3A%E2%82%AC%F0%9F%98%80',
      'Y2xpZW50K2lkKi0uXzpzJUMzJUE5Y3JldCUzQSVFMiU4MiVBQyVGMCU5RiU5OCU4MA==',
    ],
  ])(
    'form-encodes the id %j and secret %j before base64, as the token endpoint does',
    async (clientId, clientSecret, credentials, encoded) => {
      await revoke(
        { ...config, clientId, clientSecret },
        { tokenToRevoke: 'fixture-token', includeBasicAuth: true }
      );
      const { Authorization } = fetchMock.mock.calls[0][1].headers;
      expect(Authorization).toBe(`Basic ${encoded}`);
      expect(Buffer.from(encoded, 'base64').toString('utf8')).toBe(credentials);
      const [id, secret] = credentials.split(':') as [string, string];
      expect(new URLSearchParams(`id=${id}&secret=${secret}`).get('secret')).toBe(clientSecret);
      expect(new URLSearchParams(`id=${id}`).get('id')).toBe(clientId);
    }
  );

  it.each([
    ['no clientSecret', undefined],
    ['a clientSecret that is not a string', 7],
  ])('rejects includeBasicAuth with %s before making a request', async (_, clientSecret) => {
    const call = revoke(unchecked({ ...config, clientSecret }), {
      tokenToRevoke: 'fixture-token',
      includeBasicAuth: true,
    });
    await expect(call).rejects.toThrow('Config error: includeBasicAuth needs a clientSecret string');
    expect(fetch).not.toHaveBeenCalled();
  });

  it('keeps the network error of a failed revocation as the cause', async () => {
    const failure = new TypeError('Fixture network failure');
    fetchMock.mockRejectedValueOnce(failure);
    const rejection = await revoke(config, { tokenToRevoke: 'fixture-token' }).catch(
      (error: unknown) => error
    );
    expect(rejection).toBeInstanceOf(Error);
    expect(rejection).toMatchObject({ message: 'Failed to revoke token', cause: failure });
    expect(fetch).toHaveBeenCalledTimes(1);
  });

  it('rejects a missing token before making a request', async () => {
    await expect(revoke(config, unchecked({}))).rejects.toThrow('Please include the token to revoke');
    expect(fetch).not.toHaveBeenCalled();
  });

  describe('the https rule, as for the native calls', () => {
    const insecureMessage =
      'Only https connections are permitted; set dangerouslyAllowInsecureHttpRequests to allow http';
    const discovered = (revocationEndpoint: string) =>
      fetchMock.mockResolvedValueOnce({
        json: jest.fn().mockResolvedValue({ revocation_endpoint: revocationEndpoint }),
      });

    it.each(['http://fixture.example/revoke', 'HTTP://fixture.example/revoke'])(
      'rejects the configured endpoint %s without sending the token',
      async revocationEndpoint => {
        const call = revoke(
          unchecked({ ...config, serviceConfiguration: { revocationEndpoint }, clientSecret: 's' }),
          { tokenToRevoke: 'fixture-token', includeBasicAuth: true }
        );
        await expect(call).rejects.toMatchObject({ code: 'configuration_error', message: insecureMessage });
        expect(fetch).not.toHaveBeenCalled();
      }
    );

    it('rejects an http issuer before fetching its discovery document', async () => {
      const call = revoke(
        { clientId: config.clientId, issuer: 'http://fixture.example' },
        { tokenToRevoke: 'fixture-token' }
      );
      await expect(call).rejects.toMatchObject({ code: 'configuration_error', message: insecureMessage });
      expect(fetch).not.toHaveBeenCalled();
    });

    it('rejects an http endpoint from an https discovery document without sending the token', async () => {
      discovered('http://fixture.example/revoke');
      const call = revoke(
        { clientId: config.clientId, issuer: 'https://fixture.example' },
        { tokenToRevoke: 'fixture-token' }
      );
      await expect(call).rejects.toMatchObject({ code: 'configuration_error', message: insecureMessage });
      expect(fetch).toHaveBeenCalledTimes(1);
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
        expect(fetch).not.toHaveBeenCalled();
      }
    );

    it('allows http for the issuer and the endpoint with dangerouslyAllowInsecureHttpRequests', async () => {
      discovered('http://fixture.example/revoke');
      await revoke(
        { clientId: config.clientId, issuer: 'http://fixture.example', dangerouslyAllowInsecureHttpRequests: true },
        { tokenToRevoke: 'fixture-token' }
      );
      expect(fetch).toHaveBeenNthCalledWith(1, 'http://fixture.example/.well-known/openid-configuration');
      expect(fetch).toHaveBeenNthCalledWith(2, 'http://fixture.example/revoke', expect.objectContaining({ method: 'POST' }));
    });

    it('ignores an http issuer when the endpoint is configured', async () => {
      await revoke({ ...config, issuer: 'http://fixture.example' }, { tokenToRevoke: 'fixture-token' });
      expect(fetch).toHaveBeenCalledWith(endpoint, expect.objectContaining({ method: 'POST' }));
    });

    it('accepts an https scheme in any case', async () => {
      const upper = 'HTTPS://fixture.example/revoke';
      await revoke(unchecked({ ...config, serviceConfiguration: { revocationEndpoint: upper } }), { tokenToRevoke: 't' });
      expect(fetch).toHaveBeenCalledWith(upper, expect.anything());
    });
  });

  it('rejects a missing issuer and endpoint before making a request', async () => {
    await expect(
      revoke(unchecked({ clientId: config.clientId }), { tokenToRevoke: 'fixture-token' })
    ).rejects.toThrow('revocation endpoint');
    expect(fetch).not.toHaveBeenCalled();
  });
});
