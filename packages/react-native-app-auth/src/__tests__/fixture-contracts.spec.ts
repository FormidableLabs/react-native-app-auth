// The shared fixtures against the JS side: the typed error codes, the documented platform defaults
// and the result shapes the JS API answers with on its own.
import { readFileSync } from 'fs';
import { join } from 'path';
import { TurboModuleRegistry } from 'react-native';
import shapes from '../../test-fixtures/result-shapes.json';
import defaults from '../../test-fixtures/request-defaults.json';
import { prefetchConfiguration, resumePendingAuthorize, revoke } from '../index';
import type { AuthConfiguration } from '../types';
import { setPlatform } from './helpers';

jest.mock('react-native', () => {
  const RNAppAuth = {
    prefetchConfiguration: jest.fn(),
    resumePendingAuthorize: jest.fn(),
    revoke: jest.fn(),
  };
  return {
    TurboModuleRegistry: { get: (name: string) => (name === 'RNAppAuth' ? RNAppAuth : null) },
    Platform: { OS: 'ios' },
  };
});

const native = TurboModuleRegistry.get('RNAppAuth') as unknown as Record<string, jest.Mock>;
const read = (...path: string[]) => readFileSync(join(__dirname, ...path), 'utf8');
const codes: Record<string, { platforms: string[] }> = shapes.errors.codes;

/** The members of `AppAuthErrorCode` in src/types.ts, each with the doc comment above it. */
const typedCodes = (): Map<string, string> => {
  const union = /export type AppAuthErrorCode =([\s\S]*?');/.exec(read('..', 'types.ts'));
  if (!union) throw new Error('src/types.ts has no AppAuthErrorCode union');
  const members = new Map<string, string>();
  let doc = '';
  for (const part of union[1]!.split(/(\/\*\*[\s\S]*?\*\/|'[a-z_]+')/)) {
    if (part.startsWith('/**')) doc = part;
    else if (part.startsWith("'")) {
      members.set(part.slice(1, -1), doc);
      doc = '';
    }
  }
  return members;
};

describe('error codes', () => {
  it('lists every library code in AppAuthErrorCode, and nothing else', () => {
    // A code JS raises on its own (no native platform) still needs a row, with platforms [].
    expect([...typedCodes().keys()].sort()).toEqual(Object.keys(codes).sort());
  });

  it('documents a code as Android only exactly when its platforms list is ["android"]', () => {
    const androidOnly = Object.keys(codes)
      .filter((code) => codes[code]!.platforms.join() === 'android')
      .sort();
    const typedAndroidOnly = [...typedCodes()]
      .filter(([, doc]) => doc.includes('Android only'))
      .map(([code]) => code)
      .sort();
    const docsAndroidOnly = read('..', '..', '..', '..', 'docs', 'docs', 'usage', 'errors.md')
      .split('\n')
      .flatMap((line) => /^- `([a-z_]+)` - Android only/.exec(line)?.[1] ?? [])
      .sort();
    expect(typedAndroidOnly).toEqual(androidOnly);
    expect(docsAndroidOnly).toEqual(androidOnly);
  });
});

describe('platform defaults', () => {
  it('match the timeouts the configuration page states', () => {
    const config = read('..', '..', '..', '..', 'docs', 'docs', 'usage', 'config.md');
    const stated = /platform default applies: (\d+) seconds on iOS, (\d+) seconds on Android/.exec(
      config
    );
    expect(stated?.slice(1).map(Number)).toEqual([
      defaults.connectionTimeoutSeconds.ios,
      defaults.connectionTimeoutSeconds.android,
    ]);
  });
});

describe('result shapes answered in JS', () => {
  const config: AuthConfiguration = {
    issuer: 'https://fixture.example',
    clientId: 'fixture-client',
    redirectUrl: 'com.fixture:/callback',
    scopes: ['openid'],
  };
  const prefetch = shapes.results.prefetchConfiguration.shape;

  beforeEach(() => {
    native.prefetchConfiguration!.mockReset();
    native.resumePendingAuthorize!.mockReset();
  });

  it('resolves the iOS resume and prefetch values without a native call', async () => {
    setPlatform('ios');
    await expect(resumePendingAuthorize()).resolves.toBe(
      shapes.results.resumePendingAuthorize.shape.ios
    );
    await expect(prefetchConfiguration(config)).resolves.toBe(prefetch.js.ios);
    expect(native.resumePendingAuthorize).not.toHaveBeenCalled();
    expect(native.prefetchConfiguration).not.toHaveBeenCalled();
  });

  it('maps the Android prefetch outcome to the fixture values', async () => {
    setPlatform('android');
    native.prefetchConfiguration!.mockResolvedValueOnce(prefetch.native.android.found);
    await expect(prefetchConfiguration(config)).resolves.toBe(prefetch.js.android.nativeResolved);
    native.prefetchConfiguration!.mockRejectedValueOnce(new Error('Fixture discovery failure'));
    const warn = jest.spyOn(console, 'warn').mockImplementation(() => {});
    try {
      await expect(prefetchConfiguration(config)).resolves.toBe(prefetch.js.android.nativeRejected);
    } finally {
      warn.mockRestore();
    }
  });

  it.each(['ios', 'android'] as const)(
    'maps the native revoke value on %s to the fixture value',
    async (platform) => {
      setPlatform(platform);
      const revokeShape = shapes.results.revoke.shape;
      native.revoke!.mockResolvedValueOnce(revokeShape.native[platform]);
      const resolved = await revoke(
        { clientId: 'fixture-client', issuer: 'https://fixture.example' },
        { tokenToRevoke: 'fixture-token' }
      );
      expect(typeof resolved).toBe(revokeShape.js);
    }
  );
});
