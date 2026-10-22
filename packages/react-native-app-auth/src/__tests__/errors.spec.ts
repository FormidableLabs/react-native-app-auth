import { isAppAuthError } from '../errors';

describe('isAppAuthError', () => {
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
