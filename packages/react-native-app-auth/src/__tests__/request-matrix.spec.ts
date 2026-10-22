import { NativeModules, Platform } from 'react-native';
import type { PlatformOSType } from 'react-native';
import matrix from '../../test-fixtures/request-matrix.json';
import {
  buildAuthorizeRequest,
  buildLogoutRequest,
  buildPrefetchConfigurationRequest,
  buildRefreshRequest,
  buildRegisterRequest,
  buildResumePendingAuthorizeRequest,
} from '../adapter';
import * as api from '../index';
import { toPositionalArgs } from '../positional';

jest.mock('react-native', () => ({
  NativeModules: {
    RNAppAuth: {
      prefetchConfiguration: jest.fn(),
      register: jest.fn(),
      authorize: jest.fn(),
      resumePendingAuthorize: jest.fn(),
      refresh: jest.fn(),
      logout: jest.fn(),
    },
  },
  Platform: { OS: 'ios' },
}));
jest.mock('react-native-base64', () => ({ encode: jest.fn() }));

type Method = keyof typeof toPositionalArgs;
type Platforms = 'ios' | 'android';
type MatrixCase = {
  id: string;
  method: Method;
  args: unknown[];
  request: object;
  positional: Record<Platforms, unknown[] | null>;
};

const cases = matrix.cases as unknown as MatrixCase[];
const platforms: Platforms[] = ['ios', 'android'];

// The fixture's inputs are untyped JSON, so the calls below go through loosely typed views.
type Loose = (...args: unknown[]) => unknown;
const builders: Record<Method, Loose> = {
  prefetchConfiguration: buildPrefetchConfigurationRequest as Loose,
  register: buildRegisterRequest as Loose,
  authorize: buildAuthorizeRequest as Loose,
  resumePendingAuthorize: buildResumePendingAuthorizeRequest as Loose,
  refresh: buildRefreshRequest as Loose,
  logout: buildLogoutRequest as Loose,
};
const positional = toPositionalArgs as unknown as Record<Method, Loose>;
const publicApi = api as unknown as Record<Method, Loose>;
const nativeModule = NativeModules.RNAppAuth as Record<Method, jest.Mock>;

const revive = (args: unknown[]): unknown[] =>
  args.map(arg => (arg === matrix.undefinedMarker ? undefined : arg));

const setPlatform = (os: PlatformOSType) => {
  (Platform as { OS: PlatformOSType }).OS = os;
};

describe('request matrix fixture', () => {
  it('covers every native call', () => {
    expect(new Set(cases.map(entry => entry.method))).toStrictEqual(
      new Set(Object.keys(toPositionalArgs))
    );
  });

  describe.each(cases)('$id', entry => {
    it('builds the request object', () => {
      expect(builders[entry.method](...entry.args)).toStrictEqual(entry.request);
    });

    it.each(platforms)('turns the request into the 9.0.0 arguments on %s', platform => {
      const expected = entry.positional[platform];
      // Platforms without a native call have nothing to convert.
      const actual =
        expected === null
          ? null
          : positional[entry.method](platform, entry.request, entry.args[0]);
      expect(actual).toStrictEqual(expected === null ? null : revive(expected));
    });

    it.each(platforms)('sends exactly those arguments through the public API on %s', async platform => {
      setPlatform(platform);
      const native = nativeModule[entry.method];
      native.mockReset();
      native.mockResolvedValue(null);

      await publicApi[entry.method](...entry.args);

      const expected = entry.positional[platform];
      expect(native.mock.calls).toStrictEqual(expected === null ? [] : [revive(expected)]);
    });
  });
});
