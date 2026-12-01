import type { AppAuthError } from './types';

type NativeErrorFields = {
  nativeError?: unknown;
  userInfo?: { nativeError?: unknown } | null;
};

/**
 * Lifts `userInfo.nativeError` from a native rejection to `error.nativeError`, in place. The error
 * keeps its identity, code and message, and a top-level `nativeError` that is already set wins.
 */
export const normalizeNativeAuthError = <T>(error: T): T => {
  if (!error || (typeof error !== 'object' && typeof error !== 'function')) {
    return error;
  }

  const fields = error as NativeErrorFields;
  if (fields.nativeError) {
    return error;
  }

  const nativeError = fields.userInfo && fields.userInfo.nativeError;
  if (nativeError) {
    fields.nativeError = nativeError;
  }

  return error;
};

export const wrapNativeAuthPromise = <T>(promise: T | PromiseLike<T>): Promise<T> =>
  Promise.resolve(promise).catch(error => Promise.reject(normalizeNativeAuthError(error)));

/** The error every public call rejects with when its configuration is invalid. */
export const configurationError = (message: string): AppAuthError => {
  const error = new Error(message) as AppAuthError;
  error.code = 'configuration_error';
  return error;
};

/** True for an `Error` carrying a string `code`, the shape this library rejects with. */
export const isAppAuthError = (value: unknown): value is AppAuthError =>
  value instanceof Error && typeof (value as { code?: unknown }).code === 'string';
