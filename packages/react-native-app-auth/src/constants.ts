// The native modules apply their own timeout default (iOS 60 s, Android 15 s). `revoke` sends the
// Android default on both platforms unless the app sets one. Exported because 9.x exported them.
export const SECOND_IN_MS = 1000;
export const DEFAULT_TIMEOUT_IOS = 60;
export const DEFAULT_TIMEOUT_ANDROID = 15;
