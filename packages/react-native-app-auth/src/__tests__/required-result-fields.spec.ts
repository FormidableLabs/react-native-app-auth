// A native result without a field RFC 6749 requires rejects, the same way on both platforms,
// instead of resolving with the field undefined.
import { TurboModuleRegistry } from 'react-native';
import { authorize, refresh, register, resumePendingAuthorize } from '../index';
import type { AnyAuthConfiguration, AuthConfiguration } from '../types';
import { setPlatform } from './helpers';

jest.mock('react-native', () => {
  const RNAppAuth = {
    authorize: jest.fn(),
    refresh: jest.fn(),
    registerClient: jest.fn(),
    resumePendingAuthorize: jest.fn(),
  };
  return {
    TurboModuleRegistry: { get: (name: string) => (name === 'RNAppAuth' ? RNAppAuth : null) },
    Platform: { OS: 'ios' },
  };
});

const native = TurboModuleRegistry.get('RNAppAuth') as unknown as Record<string, jest.Mock>;

const config: AuthConfiguration = {
  issuer: 'https://fixture.example',
  clientId: 'fixture-client',
  redirectUrl: 'com.fixture:/callback',
  scopes: ['openid'],
};

const tokens = {
  accessToken: 'fixture-access',
  tokenType: 'Bearer',
  scopes: ['openid'],
  authorizeAdditionalParameters: {},
  tokenAdditionalParameters: {},
};
const code = { authorizationCode: 'fixture-code', state: 'fixture-state', scopes: [], additionalParameters: {} };
const refreshed = { accessToken: 'fixture-access', tokenType: 'Bearer', additionalParameters: {} };

const without = <T extends object>(result: T, key: keyof T): object => {
  const copy = { ...result } as Record<string, unknown>;
  delete copy[key as string];
  return copy;
};

describe.each(['ios', 'android'] as const)('required result fields on %s', (platform) => {
  beforeEach(() => {
    setPlatform(platform);
    Object.values(native).forEach((mock) => mock.mockReset());
  });

  it.each([
    ['no accessToken', without(tokens, 'accessToken')],
    ['no tokenType', without(tokens, 'tokenType')],
    ['an empty accessToken', { ...tokens, accessToken: '' }],
  ])('rejects an authorize token result with %s', async (_, result) => {
    native.authorize!.mockResolvedValue(result);
    await expect(authorize(config)).rejects.toMatchObject({ code: 'token_exchange_failed' });
  });

  it('rejects a skipCodeExchange result without authorizationCode', async () => {
    native.authorize!.mockResolvedValue(without(code, 'authorizationCode'));
    await expect(authorize({ ...config, skipCodeExchange: true })).rejects.toMatchObject({
      code: 'authentication_failed',
    });
  });

  it('resolves a skipCodeExchange result whose front-channel tokens are absent', async () => {
    native.authorize!.mockResolvedValue(code);
    await expect(authorize({ ...config, skipCodeExchange: true })).resolves.toBe(code);
  });

  it('resolves a complete token result unchanged', async () => {
    native.authorize!.mockResolvedValue(tokens);
    await expect(authorize(config)).resolves.toBe(tokens);
  });

  it.each([
    ['accessToken', without(refreshed, 'accessToken')],
    ['tokenType', without(refreshed, 'tokenType')],
  ])('rejects a refresh result without %s', async (_, result) => {
    native.refresh!.mockResolvedValue(result);
    await expect(refresh(config, { refreshToken: 'fixture-refresh' })).rejects.toMatchObject({
      code: 'token_refresh_failed',
    });
  });

  it('resolves a complete refresh result unchanged', async () => {
    native.refresh!.mockResolvedValue(refreshed);
    await expect(refresh(config, { refreshToken: 'fixture-refresh' })).resolves.toBe(refreshed);
  });
});

describe('required fields of a registration result', () => {
  const registration = { clientId: 'fixture-client', additionalParameters: {} };
  const registerConfig = { issuer: 'https://fixture.example', redirectUrls: ['com.fixture:/callback'] };

  beforeEach(() => {
    native.registerClient!.mockReset();
  });

  it.each([
    ['without clientId', without(registration, 'clientId')],
    ['with an empty clientId', { ...registration, clientId: '' }],
  ])('rejects a registration result %s', async (_, result) => {
    native.registerClient!.mockResolvedValue(result);
    await expect(register(registerConfig)).rejects.toMatchObject({
      code: 'registration_failed',
      message: 'The registration response has no clientId',
    });
  });

  it('resolves a registration result with a clientId unchanged', async () => {
    native.registerClient!.mockResolvedValue(registration);
    await expect(register(registerConfig)).resolves.toBe(registration);
  });
});

describe('required result fields of a recovered result (Android)', () => {
  beforeEach(() => {
    setPlatform('android');
    native.resumePendingAuthorize!.mockReset();
  });

  it('rejects a recovered token result without accessToken', async () => {
    native.resumePendingAuthorize!.mockResolvedValue(without(tokens, 'accessToken'));
    await expect(resumePendingAuthorize()).rejects.toMatchObject({ code: 'token_exchange_failed' });
  });

  it('rejects a recovered code result without authorizationCode', async () => {
    native.resumePendingAuthorize!.mockResolvedValue(without(code, 'authorizationCode'));
    await expect(resumePendingAuthorize({ skipCodeExchange: true })).rejects.toMatchObject({
      code: 'authentication_failed',
    });
  });

  it('still resolves null when nothing was claimed', async () => {
    native.resumePendingAuthorize!.mockResolvedValue(null);
    await expect(resumePendingAuthorize()).resolves.toBeNull();
  });
});

describe('a result is checked against the skipCodeExchange value at call time', () => {
  const deferred = () => {
    let resolve!: (value: unknown) => void;
    const promise = new Promise((done) => {
      resolve = done;
    });
    return { promise, resolve };
  };

  beforeEach(() => {
    setPlatform('android');
    Object.values(native).forEach((mock) => mock.mockReset());
  });

  it.each([
    ['authorize', 'authorize'],
    ['resumePendingAuthorize', 'resumePendingAuthorize'],
  ] as const)('%s resolves a code result when skipCodeExchange changes during the call', async (name, method) => {
    const pending = deferred();
    native[method]!.mockReturnValue(pending.promise);
    const shared: AnyAuthConfiguration = { ...config, skipCodeExchange: true };
    const call = name === 'authorize' ? authorize(shared) : resumePendingAuthorize(shared);
    shared.skipCodeExchange = false;
    pending.resolve(code);
    await expect(call).resolves.toBe(code);
  });

  it.each([
    ['authorize', 'authorize'],
    ['resumePendingAuthorize', 'resumePendingAuthorize'],
  ] as const)('%s resolves a token result when skipCodeExchange changes during the call', async (name, method) => {
    const pending = deferred();
    native[method]!.mockReturnValue(pending.promise);
    const shared: AnyAuthConfiguration = { ...config, skipCodeExchange: false };
    const call = name === 'authorize' ? authorize(shared) : resumePendingAuthorize(shared);
    shared.skipCodeExchange = true;
    pending.resolve(tokens);
    await expect(call).resolves.toBe(tokens);
  });
});
