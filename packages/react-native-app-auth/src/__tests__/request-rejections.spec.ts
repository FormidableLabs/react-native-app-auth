import { TurboModuleRegistry } from 'react-native';
import matrix from '../../test-fixtures/request-matrix.json';
import fixture from '../../test-fixtures/request-rejections.json';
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

type Row = {
  id: string;
  case: string;
  arg?: number;
  config?: Record<string, unknown>;
  request?: Record<string, unknown>;
  remove?: string[];
  js: 'throws' | 'sends';
  android: 'accepts' | 'rejects';
  ios: 'accepts' | 'rejects';
};
type MatrixCase = {
  id: string;
  method: string;
  nativeMethod: string;
  platforms: string[];
  args: Record<string, unknown>[];
  request: Record<string, unknown>;
};

const rows = fixture.rows as Row[];
const cases = matrix.cases as unknown as MatrixCase[];
const publicApi = api as unknown as Record<string, (...args: unknown[]) => Promise<unknown>>;
const nativeModule = TurboModuleRegistry.get('RNAppAuth') as unknown as Record<string, jest.Mock>;

const patched = (
  value: Record<string, unknown>,
  patch: Record<string, unknown> = {},
  remove: string[] = []
) => {
  const copy: Record<string, unknown> = {
    ...(JSON.parse(JSON.stringify(value)) as Record<string, unknown>),
    ...patch,
  };
  for (const key of remove) delete copy[key];
  return copy;
};

const caseOf = (row: Row): MatrixCase => {
  const found = cases.find((entry) => entry.id === row.case);
  if (!found) throw new Error(`${row.id}: request-matrix.json has no case ${row.case}`);
  return found;
};

describe('request rejection rows', () => {
  it('patch cases both native parsers read, with known outcomes', () => {
    for (const row of rows) {
      expect([row.id, caseOf(row).platforms]).toEqual([row.id, ['ios', 'android']]);
      expect([row.id, row.js, row.android, row.ios]).toEqual([
        row.id,
        expect.stringMatching(/^(throws|sends)$/),
        expect.stringMatching(/^(accepts|rejects)$/),
        expect.stringMatching(/^(accepts|rejects)$/),
      ]);
    }
  });

  it('never let JS send a request that only one platform rejects', () => {
    const lateOnOnePlatform = rows.filter((row) => row.js === 'sends' && row.android !== row.ios);
    expect(lateOnOnePlatform.map((row) => row.id)).toEqual([]);
  });

  describe.each(rows)('$id', (row) => {
    it.each(['ios', 'android'] as const)(`%s: JS ${row.js}`, async (platform) => {
      setPlatform(platform);
      for (const mock of Object.values(nativeModule)) {
        mock.mockReset();
        mock.mockResolvedValue(completeResult);
      }
      const entry = caseOf(row);
      const index = row.arg ?? 0;
      const args = entry.args.map((arg, i) =>
        i === index ? patched(arg, row.config, row.remove) : arg
      );

      const call = publicApi[entry.method]!(...args);

      if (row.js === 'throws') {
        await expect(call).rejects.toMatchObject({ code: 'configuration_error' });
        expect(Object.values(nativeModule).filter((mock) => mock.mock.calls.length > 0)).toEqual(
          []
        );
      } else {
        await call;
        expect(nativeModule[entry.nativeMethod]!.mock.calls).toStrictEqual([
          [patched(entry.request, row.request, row.remove)],
        ]);
      }
    });
  });
});
