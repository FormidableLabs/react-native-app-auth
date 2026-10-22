// Informational since 10.0: the native modules apply the timeout default (iOS 60 s, Android 15 s)
// and Android's conversion to milliseconds. Kept exported because 9.x exported them.
export const SECOND_IN_MS = 1000;
export const DEFAULT_TIMEOUT_IOS = 60;
export const DEFAULT_TIMEOUT_ANDROID = 15;
