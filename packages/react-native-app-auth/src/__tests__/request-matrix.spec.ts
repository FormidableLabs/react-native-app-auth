import { TurboModuleRegistry } from 'react-native';
import matrix from '../../test-fixtures/request-matrix.json';
import {
  buildAuthorizeRequest,
  buildLogoutRequest,
  buildPrefetchConfigurationRequest,
  buildRefreshRequest,
  buildRegisterRequest,
  buildResumePendingAuthorizeRequest,
  buildRevokeRequest,
} from '../adapter';
import * as api from '../index';
import type { Spec } from '../NativeRNAppAuth';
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

type Method = keyof typeof builders | 'cancel';
type NativeMethod = Exclude<keyof Spec, keyof object | 'getConstants'>;
type Platforms = 'ios' | 'android';
type MatrixCase = {
  id: string;
  method: Method;
  nativeMethod: NativeMethod;
  platforms: Platforms[];
  args: unknown[];
  // null for a spec method that takes no request.
  request: object | null;
};

const cases = matrix.cases as unknown as MatrixCase[];
const platforms: Platforms[] = ['ios', 'android'];

// The fixture's inputs are untyped JSON, so the calls below go through loosely typed views.
type Loose = (...args: unknown[]) => unknown;
const builders = {
  prefetchConfiguration: buildPrefetchConfigurationRequest as Loose,
  register: buildRegisterRequest as Loose,
  authorize: buildAuthorizeRequest as Loose,
  resumePendingAuthorize: buildResumePendingAuthorizeRequest as Loose,
  refresh: buildRefreshRequest as Loose,
  logout: buildLogoutRequest as Loose,
  revoke: buildRevokeRequest as Loose,
};
const publicApi = api as unknown as Record<Method, Loose>;
const nativeModule = TurboModuleRegistry.get('RNAppAuth') as unknown as Record<
  NativeMethod,
  jest.Mock
>;

describe('request matrix fixture', () => {
  it('covers every public call that reaches native code', () => {
    expect(new Set(cases.map(entry => entry.method))).toStrictEqual(
      new Set([...Object.keys(builders), 'cancel'])
    );
  });

  it('names only spec methods, and every spec method', () => {
    expect(new Set(cases.map(entry => entry.nativeMethod))).toStrictEqual(
      new Set(Object.keys(nativeModule))
    );
  });

  describe.each(cases)('$id', entry => {
    it('builds the request object', () => {
      if (entry.method === 'cancel') {
        expect(entry.request).toBeNull();
        return;
      }
      expect(builders[entry.method](...entry.args)).toStrictEqual(entry.request);
    });

    it.each(platforms)('sends exactly that request to the TurboModule on %s', async platform => {
      setPlatform(platform);
      for (const mock of Object.values(nativeModule)) {
        mock.mockReset();
        mock.mockResolvedValue(completeResult);
      }

      await publicApi[entry.method](...entry.args);

      const native = nativeModule[entry.nativeMethod];
      const sent = entry.request === null ? [] : [entry.request];
      expect(native.mock.calls).toStrictEqual(entry.platforms.includes(platform) ? [sent] : []);
      // No other spec method is called on the way.
      const others = Object.entries(nativeModule).filter(([name]) => name !== entry.nativeMethod);
      expect(others.filter(([, mock]) => mock.mock.calls.length > 0)).toStrictEqual([]);
    });
  });
});
