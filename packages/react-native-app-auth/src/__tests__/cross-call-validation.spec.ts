import { TurboModuleRegistry } from 'react-native';
import matrix from '../../test-fixtures/request-matrix.json';
import * as api from '../index';
import { completeResult, setPlatform } from './helpers';

jest.mock('react-native', () => {
  const RNAppAuth = {
    prefetchConfiguration: jest.fn(),
    registerClient: jest.fn(),
    authorize: jest.fn(),
    resumePendingAuthorize: jest.fn(),
    refresh: jest.fn(),
    logout: jest.fn(),
    cancel: jest.fn(),
    revoke: jest.fn(),
  };
  return {
    TurboModuleRegistry: { get: (name: string) => (name === 'RNAppAuth' ? RNAppAuth : null) },
    Platform: { OS: 'ios' },
  };
});

type Platforms = 'ios' | 'android';
type MatrixCase = {
  id: string;
  method: string;
  nativeMethod: string;
  platforms: Platforms[];
  args: unknown[];
};
type Field =
  | 'customHeaders'
  | 'additionalHeaders'
  | 'connectionTimeoutSeconds'
  | 'clientAuthMethod'
  | 'additionalParameters';
const bothPlatforms: Platforms[] = ['ios', 'android'];

const cases = matrix.cases as unknown as MatrixCase[];
const publicApi = api as unknown as Record<string, (...args: unknown[]) => unknown>;
const nativeModule = TurboModuleRegistry.get('RNAppAuth') as unknown as Record<string, jest.Mock>;

// One row per (call, platform) for each call whose configuration takes the field in the matrix,
// on each platform where that call reaches native code. The base arguments are the matrix row's.
// `everyPlatform` adds the platforms where the call answers in JS: a bad configuration rejects
// there too, so an app that tests on iOS first finds it.
const callsTaking = (field: Field, everyPlatform = false) => {
  const byMethod = new Map<string, MatrixCase>();
  for (const entry of cases) {
    const config = entry.args[0];
    if (config && typeof config === 'object' && field in config && !byMethod.has(entry.method)) {
      byMethod.set(entry.method, entry);
    }
  }
  return [...byMethod.values()].flatMap(entry =>
    (everyPlatform ? bothPlatforms : entry.platforms).map(platform => ({
      method: entry.method,
      platform,
      entry,
    }))
  );
};

const withField = (entry: MatrixCase, field: Field, value: unknown): unknown[] => {
  const [config, ...rest] = entry.args as [Record<string, unknown>, ...unknown[]];
  const next = { ...config, [field]: value };
  if (value === undefined) {
    delete next[field];
  }
  return [next, ...rest];
};

const resetNative = (): void => {
  for (const mock of Object.values(nativeModule)) {
    mock.mockReset();
    mock.mockResolvedValue(completeResult);
  }
};

const nativeCalls = (): string[] =>
  Object.entries(nativeModule)
    .filter(([, mock]) => mock.mock.calls.length > 0)
    .map(([name]) => name);

const call = (method: string, args: unknown[]): Promise<unknown> =>
  publicApi[method]!(...args) as Promise<unknown>;

const expectConfigError = async (method: string, platform: Platforms, args: unknown[]) => {
  setPlatform(platform);
  resetNative();
  await expect(call(method, args)).rejects.toMatchObject({
    code: 'configuration_error',
    message: expect.stringMatching(/^Config error:/),
  });
  expect(nativeCalls()).toStrictEqual([]);
};

const badHeaderMaps: [string, Record<string, string>][] = [
  ['a name with a space', { 'Bad Name': 'value' }],
  ['a value with a line feed', { 'X-Ok': 'a\nb' }],
];

describe('validation is the same for every call that takes the option', () => {
  it('finds the calls in the request matrix', () => {
    const methods = (field: Field) => [...new Set(callsTaking(field).map(row => row.method))].sort();
    expect(methods('customHeaders')).toStrictEqual([
      'authorize',
      'prefetchConfiguration',
      'refresh',
      'register',
      'resumePendingAuthorize',
    ]);
    expect(methods('additionalHeaders')).toStrictEqual([
      'authorize',
      'prefetchConfiguration',
      'refresh',
      'register',
      'resumePendingAuthorize',
    ]);
    expect(methods('connectionTimeoutSeconds')).toStrictEqual([
      'authorize',
      'prefetchConfiguration',
      'refresh',
      'register',
      'resumePendingAuthorize',
      'revoke',
    ]);
    expect(methods('clientAuthMethod')).toStrictEqual([
      'authorize',
      'prefetchConfiguration',
      'refresh',
      'resumePendingAuthorize',
    ]);
    expect(methods('additionalParameters')).toStrictEqual([
      'authorize',
      'logout',
      'prefetchConfiguration',
      'refresh',
      'register',
      'resumePendingAuthorize',
    ]);
  });

  describe.each(callsTaking('additionalHeaders', true))('$method on $platform', ({ method, platform, entry }) => {
    it.each(badHeaderMaps)('rejects additionalHeaders with %s before native code', async (_, headers) => {
      await expectConfigError(method, platform, withField(entry, 'additionalHeaders', headers));
    });
  });

  describe.each(callsTaking('customHeaders', true))('$method on $platform', ({ method, platform, entry }) => {
    describe.each(['authorize', 'token', 'register'])('customHeaders.%s', kind => {
      it.each(badHeaderMaps)('rejects %s before native code', async (_, headers) => {
        await expectConfigError(method, platform, withField(entry, 'customHeaders', { [kind]: headers }));
      });
    });
  });

  describe.each(callsTaking('connectionTimeoutSeconds', true))(
    '$method on $platform',
    ({ method, platform, entry }) => {
      it.each([0, -1, NaN, Infinity, -Infinity])(
        'rejects connectionTimeoutSeconds %p before native code',
        async timeout => {
          await expectConfigError(method, platform, withField(entry, 'connectionTimeoutSeconds', timeout));
        }
      );
    }
  );

  describe.each(callsTaking('connectionTimeoutSeconds'))(
    '$method on $platform',
    ({ method, platform, entry }) => {
      // null is not in the types; it meant "unset" in 9.x and still does.
      it.each([undefined, null, 0.5, 7])('accepts connectionTimeoutSeconds %p', async timeout => {
        setPlatform(platform);
        resetNative();
        await call(method, withField(entry, 'connectionTimeoutSeconds', timeout));
        expect(nativeCalls()).toStrictEqual([entry.nativeMethod]);
      });
    }
  );

  // Both native parsers read any string and treat everything but "post" as Basic, so JS is the
  // only place an unknown method can be caught.
  describe.each(callsTaking('clientAuthMethod', true))('$method on $platform', ({ method, platform, entry }) => {
    it.each(['none', 'client_secret_post', 'POST', '', false, 1])(
      'rejects clientAuthMethod %p before native code',
      async value => {
        await expectConfigError(method, platform, withField(entry, 'clientAuthMethod', value));
      }
    );
  });

  describe.each(callsTaking('clientAuthMethod'))('$method on $platform', ({ method, platform, entry }) => {
    it.each(['basic', 'post', undefined, null])('accepts clientAuthMethod %p', async value => {
      setPlatform(platform);
      resetNative();
      await call(method, withField(entry, 'clientAuthMethod', value));
      expect(nativeCalls()).toStrictEqual([entry.nativeMethod]);
    });
  });

  // Decision, not accident: only authorize refuses the parameters the library sends itself. The
  // other calls pass them to native code as they are.
  describe.each(callsTaking('additionalParameters'))('$method on $platform', ({ method, platform, entry }) => {
    const refuses = method === 'authorize';
    it(`${refuses ? 'rejects' : 'sends'} a reserved additionalParameters key`, async () => {
      const args = withField(entry, 'additionalParameters', { client_id: 'other' });
      if (refuses) {
        await expectConfigError(method, platform, args);
      } else {
        setPlatform(platform);
        resetNative();
        await call(method, args);
        expect(nativeCalls()).toStrictEqual([entry.nativeMethod]);
      }
    });
  });
});
