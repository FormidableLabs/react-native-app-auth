// Shared by the specs; excluded from Jest's test match in package.json.
import { Platform } from 'react-native';
import type { PlatformOSType } from 'react-native';

/** Passes an input that breaks the public types on purpose, because the runtime checks are under test. */
export const unchecked = <T>(value: unknown): T => value as T;

/** Sets the mocked `Platform.OS`, which the react-native types declare read-only. */
export const setPlatform = (os: PlatformOSType): void => {
  (Platform as { OS: PlatformOSType }).OS = os;
};

/** A native result every method resolves with: it has the fields the JS API requires. */
export const completeResult = {
  accessToken: 'fixture-access',
  tokenType: 'Bearer',
  authorizationCode: 'fixture-code',
  clientId: 'fixture-client',
};
