import invariant from 'invariant';

/**
 * Config checks, unchanged from 9.x apart from the header name and value checks added in 10.0.
 * Inputs are `unknown` because JavaScript callers can pass anything; the messages and the order
 * each public call runs them in are part of the behaviour.
 */

// Reads a property the way `value.key` did in 9.x; only called once `value` is known to be truthy.
const read = (value: unknown, key: string): unknown => (value as Record<string, unknown>)[key];

const validateIssuer = (issuer: unknown): boolean =>
  typeof issuer === 'string' && issuer.length > 0;

export const validateIssuerOrServiceConfigurationEndpoints = (
  issuer: unknown,
  serviceConfiguration: unknown
): void => {
  invariant(
    validateIssuer(issuer) ||
      (!!serviceConfiguration &&
        typeof read(serviceConfiguration, 'authorizationEndpoint') === 'string' &&
        typeof read(serviceConfiguration, 'tokenEndpoint') === 'string'),
    'Config error: you must provide either an issuer or a service endpoints'
  );
};

export const validateIssuerOrServiceConfigurationRegistrationEndpoint = (
  issuer: unknown,
  serviceConfiguration: unknown
): void => {
  invariant(
    validateIssuer(issuer) ||
      (!!serviceConfiguration &&
        typeof read(serviceConfiguration, 'registrationEndpoint') === 'string'),
    'Config error: you must provide either an issuer or a registration endpoint'
  );
};

export const validateIssuerOrServiceConfigurationRevocationEndpoint = (
  issuer: unknown,
  serviceConfiguration: unknown
): void => {
  invariant(
    validateIssuer(issuer) ||
      (!!serviceConfiguration &&
        typeof read(serviceConfiguration, 'revocationEndpoint') === 'string'),
    'Config error: you must provide either an issuer or a revocation endpoint'
  );
};

export const validateIssuerOrServiceConfigurationEndSessionEndpoint = (
  issuer: unknown,
  serviceConfiguration: unknown
): void => {
  invariant(
    validateIssuer(issuer) ||
      (!!serviceConfiguration &&
        typeof read(serviceConfiguration, 'endSessionEndpoint') === 'string'),
    'Config error: you must provide either an issuer or an end session endpoint'
  );
};

export const validateClientId = (clientId: unknown): void => {
  invariant(typeof clientId === 'string', 'Config error: clientId must be a string');
};

export const validateRedirectUrl = (redirectUrl: unknown): void => {
  invariant(typeof redirectUrl === 'string', 'Config error: redirectUrl must be a string');
};

// RFC 9110 field names are tokens; values may hold tab, spaces and visible or non-ASCII text, but
// no other control character. Android's connection throws on these, and a CR or LF would split
// the request. The value stays out of the message: it can be a secret.
const headerNamePattern = /^[!#$%&'*+\-.^_`|~0-9A-Za-z]+$/;
// eslint-disable-next-line no-control-regex
const headerValueControlPattern = /[\u0000-\u0008\u000A-\u001F\u007F-\u009F]/;

const validateHeaderEntries = (headers: object): void => {
  Object.entries(headers).forEach(([name, value]: [string, string]) => {
    invariant(
      headerNamePattern.test(name),
      `Config error: header names must be HTTP tokens (RFC 9110), got ${JSON.stringify(name)}`
    );
    invariant(
      !headerValueControlPattern.test(value),
      `Config error: the value of header "${name}" contains a control character`
    );
  });
};

const customHeaderTypeErrorMessage =
  'Config error: customHeaders type must be { token?: { [key: string]: string }, authorize?: { [key: string]: string }, register: { [key: string]: string }}';

export const validateHeaders = (headers: unknown): void => {
  if (!headers) {
    return;
  }

  const authorizedKeys = ['token', 'authorize', 'register'];
  const keys = Object.keys(headers);
  const correctKeys = keys.filter(key => authorizedKeys.includes(key));
  invariant(
    keys.length <= authorizedKeys.length &&
      correctKeys.length > 0 &&
      correctKeys.length === keys.length,
    customHeaderTypeErrorMessage
  );

  Object.values(headers).forEach((value: unknown) => {
    invariant(typeof value === 'object', customHeaderTypeErrorMessage);
    // A null value passes the check above and throws a TypeError here, as in 9.x.
    invariant(
      Object.values(value as object).filter(key => typeof key !== 'string').length === 0,
      customHeaderTypeErrorMessage
    );
    validateHeaderEntries(value as object);
  });
};

export const validateAdditionalHeaders = (headers: unknown): void => {
  if (!headers) {
    return;
  }

  const errorMessage = 'Config error: additionalHeaders must be { [key: string]: string }';

  invariant(typeof headers === 'object', errorMessage);
  invariant(
    Object.values(headers).filter(key => typeof key !== 'string').length === 0,
    errorMessage
  );
  validateHeaderEntries(headers);
};

// Parameters the library sends itself. `state` and `nonce` are documented overrides and stay allowed.
const reservedAuthorizationParameters = [
  'client_id',
  'redirect_uri',
  'response_type',
  'scope',
  'code_challenge',
  'code_challenge_method',
];

export const validateAuthorizationParameters = (parameters: unknown): void => {
  if (!parameters || typeof parameters !== 'object') {
    return;
  }

  Object.keys(parameters).forEach(key => {
    invariant(
      !reservedAuthorizationParameters.includes(key),
      `Config error: additionalParameters cannot set "${key}"; the library sends it`
    );
  });
};

// null means unset, as in 9.x; 0, NaN and Infinity are rejected (9.x let them through).
export const validateConnectionTimeoutSeconds = (timeout: unknown): void => {
  if (timeout == null) {
    return;
  }

  invariant(typeof timeout === 'number', 'Config error: connectionTimeoutSeconds must be a number');
  invariant(
    Number.isFinite(timeout) && timeout > 0,
    'Config error: connectionTimeoutSeconds must be a finite number greater than 0'
  );
};

const isStringArray = (value: unknown): boolean =>
  Array.isArray(value) && value.every(item => typeof item === 'string');

export const validateRedirectUrls = (redirectUrls: unknown): void => {
  invariant(isStringArray(redirectUrls), 'Config error: redirectUrls must be an Array of strings');
};

export const validateOptionalStringArray = (value: unknown, name: string): void => {
  invariant(
    value == null || isStringArray(value),
    `Config error: if provided, ${name} must be an Array of strings`
  );
};

export const validateOptionalString = (value: unknown, name: string): void => {
  invariant(
    value == null || typeof value === 'string',
    `Config error: if provided, ${name} must be a string`
  );
};

export const validateRefreshToken = (refreshToken: unknown): void => {
  invariant(refreshToken, 'Please pass in a refresh token');
};

export const validateIdToken = (idToken: unknown): void => {
  invariant(idToken, 'Please pass in the ID token');
};

export const validateTokenToRevoke = (tokenToRevoke: unknown): void => {
  invariant(tokenToRevoke, 'Please include the token to revoke');
};
