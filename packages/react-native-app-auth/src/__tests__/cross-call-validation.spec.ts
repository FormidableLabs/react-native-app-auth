import { TurboModuleRegistry } from 'react-native';
import matrix from '../../test-fixtures/request-matrix.json';
import * as api from '../index';
import { setPlatform } from './helpers';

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

type Platforms = 'ios' | 'android';
type MatrixCase = {
  id: string;
  method: string;
  nativeMethod: string;
  platforms: Platforms[];
  args: unknown[];
};
type Field = 'customHeaders' | 'additionalHeaders' | 'connectionTimeoutSeconds';

const cases = matrix.cases as unknown as MatrixCase[];
const publicApi = api as unknown as Record<string, (...args: unknown[]) => unknown>;
const nativeModule = TurboModuleRegistry.get('RNAppAuth') as unknown as Record<string, jest.Mock>;

// One row per (call, platform) for each call whose configuration takes the field in the matrix,
// on each platform where that call reaches native code. The base arguments are the matrix row's.
const callsTaking = (field: Field) => {
  const byMethod = new Map<string, MatrixCase>();
  for (const entry of cases) {
    const config = entry.args[0];
    if (config && typeof config === 'object' && field in config && !byMethod.has(entry.method)) {
      byMethod.set(entry.method, entry);
    }
  }
  return [...byMethod.values()].flatMap(entry =>
    entry.platforms.map(platform => ({ method: entry.method, platform, entry }))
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
    mock.mockResolvedValue(null);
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
    ]);
    expect(methods('connectionTimeoutSeconds')).toStrictEqual([
      'authorize',
      'prefetchConfiguration',
      'refresh',
      'register',
      'resumePendingAuthorize',
    ]);
  });

  describe.each(callsTaking('additionalHeaders'))('$method on $platform', ({ method, platform, entry }) => {
    it.each(badHeaderMaps)('rejects additionalHeaders with %s before native code', async (_, headers) => {
      await expectConfigError(method, platform, withField(entry, 'additionalHeaders', headers));
    });
  });

  describe.each(callsTaking('customHeaders'))('$method on $platform', ({ method, platform, entry }) => {
    describe.each(['authorize', 'token', 'register'])('customHeaders.%s', kind => {
      it.each(badHeaderMaps)('rejects %s before native code', async (_, headers) => {
        await expectConfigError(method, platform, withField(entry, 'customHeaders', { [kind]: headers }));
      });
    });
  });

  describe.each(callsTaking('connectionTimeoutSeconds'))(
    '$method on $platform',
    ({ method, platform, entry }) => {
      it.each([0, -1, NaN, Infinity, -Infinity])(
        'rejects connectionTimeoutSeconds %p before native code',
        async timeout => {
          await expectConfigError(method, platform, withField(entry, 'connectionTimeoutSeconds', timeout));
        }
      );

      // null is not in the types; it meant "unset" in 9.x and still does.
      it.each([undefined, null, 0.5, 7])('accepts connectionTimeoutSeconds %p', async timeout => {
        setPlatform(platform);
        resetNative();
        await call(method, withField(entry, 'connectionTimeoutSeconds', timeout));
        expect(nativeCalls()).toStrictEqual([entry.nativeMethod]);
      });
    }
  );
});
