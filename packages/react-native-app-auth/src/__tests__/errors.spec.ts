import { isAppAuthError } from '../errors';
import * as api from '../index';
import { unchecked } from './helpers';

jest.mock('react-native', () => ({
  TurboModuleRegistry: { get: () => null },
  Platform: { OS: 'ios' },
}));

describe('isAppAuthError', () => {
  it('is exported from the package', () => {
    expect(api.isAppAuthError).toBe(isAppAuthError);
  });

  it('accepts a provider code from OpenID Connect, as the native modules pass it through', () => {
    const error = Object.assign(new Error('Login required'), { code: 'login_required' });
    expect(isAppAuthError(error) && error.code === 'login_required').toBe(true);
  });

  it('accepts the configuration error of an argument check', async () => {
    const rejection = await api
      .authorize(
        unchecked({ issuer: 'https://fixture.example', clientId: 7, redirectUrl: 'x', scopes: [] })
      )
      .catch((error: unknown) => error);
    expect(isAppAuthError(rejection) && rejection.code === 'configuration_error').toBe(true);
  });

  it('accepts an Error with a string code', () => {
    const error = Object.assign(new Error('Fixture failure'), { code: 'invalid_grant' });
    expect(isAppAuthError(error)).toBe(true);
  });

  it.each([
    ['an Error without a code', new Error('Fixture failure')],
    ['an Error with a non-string code', Object.assign(new Error('Fixture'), { code: 7 })],
    ['a plain object with a code', { code: 'invalid_grant', message: 'Fixture' }],
    ['null', null],
    ['a string', 'invalid_grant'],
  ])('rejects %s', (_, value) => {
    expect(isAppAuthError(value)).toBe(false);
  });
});
