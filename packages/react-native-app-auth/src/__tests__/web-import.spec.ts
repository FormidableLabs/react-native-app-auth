import { authorize } from '../index';

// react-native-web exports no `TurboModuleRegistry`.
jest.mock('react-native', () => ({
  Platform: { OS: 'web' },
}));

describe('on react-native-web', () => {
  it('imports the package without throwing, and a call rejects with the linking error', async () => {
    await expect(
      authorize({
        issuer: 'https://fixture.example',
        clientId: 'fixture-client',
        redirectUrl: 'com.fixture:/callback',
        scopes: ['openid'],
      })
    ).rejects.toThrow("The package 'react-native-app-auth' doesn't seem to be linked.");
  });
});
