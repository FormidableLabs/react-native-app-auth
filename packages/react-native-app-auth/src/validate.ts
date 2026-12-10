import { configurationError } from './errors';

/**
 * Config checks, unchanged from 9.x apart from the header name and value checks added in 10.0
 * and empty endpoint strings, which count as missing.
 * Inputs are `unknown` because JavaScript callers can pass anything; the messages and the order
 * each public call runs them in are part of the behaviour. A failed check throws an error with
 * `code: 'configuration_error'`; every public call runs them inside an async body, so it rejects.
 */

function check(condition: unknown, message: string): asserts condition {
  if (!condition) {
    throw configurationError(message);
  }
}

export const validateConfigurationObject = (value: unknown, name: string): void => {
  check(value !== null && typeof value === 'object', `Config error: the ${name} must be an object`);
};

// Reads a property the way `value.key` did in 9.x; only called once `value` is known to be truthy.
const read = (value: unknown, key: string): unknown => (value as Record<string, unknown>)[key];

const isNonEmptyString = (value: unknown): boolean => typeof value === 'string' && value.length > 0;

const validateIssuer = isNonEmptyString;

const hasEndpoints = (serviceConfiguration: unknown, ...keys: string[]): boolean =>
  !!serviceConfiguration && keys.every(key => isNonEmptyString(read(serviceConfiguration, key)));

export const validateIssuerOrServiceConfigurationEndpoints = (
  issuer: unknown,
  serviceConfiguration: unknown
): void => {
  check(
    validateIssuer(issuer) ||
      hasEndpoints(serviceConfiguration, 'authorizationEndpoint', 'tokenEndpoint'),
    'Config error: you must provide either an issuer or a service endpoints'
  );
};

export const validateIssuerOrServiceConfigurationRegistrationEndpoint = (
  issuer: unknown,
  serviceConfiguration: unknown
): void => {
  check(
    validateIssuer(issuer) ||
      hasEndpoints(serviceConfiguration, 'registrationEndpoint'),
    'Config error: you must provide either an issuer or a registration endpoint'
  );
};

export const validateIssuerOrServiceConfigurationRevocationEndpoint = (
  issuer: unknown,
  serviceConfiguration: unknown
): void => {
  check(
    validateIssuer(issuer) ||
      hasEndpoints(serviceConfiguration, 'revocationEndpoint'),
    'Config error: you must provide either an issuer or a revocation endpoint'
  );
};

export const validateIssuerOrServiceConfigurationEndSessionEndpoint = (
  issuer: unknown,
  serviceConfiguration: unknown
): void => {
  check(
    validateIssuer(issuer) ||
      hasEndpoints(serviceConfiguration, 'endSessionEndpoint'),
    'Config error: you must provide either an issuer or an end session endpoint'
  );
};

export const validateClientId = (clientId: unknown): void => {
  check(typeof clientId === 'string', 'Config error: clientId must be a string');
};

export const validateRedirectUrl = (redirectUrl: unknown): void => {
  check(typeof redirectUrl === 'string', 'Config error: redirectUrl must be a string');
};

// RFC 9110 field names are tokens; values may hold tab, spaces and visible or non-ASCII text, but
// no other control character. Android's connection throws on these, and a CR or LF would split
// the request. The value stays out of the message: it can be a secret.
const headerNamePattern = /^[!#$%&'*+\-.^_`|~0-9A-Za-z]+$/;
// eslint-disable-next-line no-control-regex
const headerValueControlPattern = /[\u0000-\u0008\u000A-\u001F\u007F-\u009F]/;

const validateHeaderEntries = (headers: object): void => {
  Object.entries(headers).forEach(([name, value]: [string, string]) => {
    check(
      headerNamePattern.test(name),
      `Config error: header names must be HTTP tokens (RFC 9110), got ${JSON.stringify(name)}`
    );
    check(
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

  check(typeof headers === 'object' && !Array.isArray(headers), customHeaderTypeErrorMessage);
  const authorizedKeys = ['token', 'authorize', 'register'];
  const keys = Object.keys(headers);
  const correctKeys = keys.filter(key => authorizedKeys.includes(key));
  check(correctKeys.length === keys.length, customHeaderTypeErrorMessage);

  Object.values(headers).forEach((value: unknown) => {
    check(value !== null && typeof value === 'object', customHeaderTypeErrorMessage);
    check(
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

  check(typeof headers === 'object', errorMessage);
  check(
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
    check(
      !reservedAuthorizationParameters.includes(key),
      `Config error: additionalParameters cannot set "${key}"; the library sends it`
    );
  });

  // OpenID Connect `claims` is a JSON object. Android hands it to AppAuth as one, so both platforms
  // reject anything else here.
  const claims = (parameters as Record<string, unknown>).claims;
  if (typeof claims === 'string') {
    let parsed: unknown;
    try {
      parsed = JSON.parse(claims);
    } catch {
      parsed = undefined;
    }
    check(
      parsed !== null && typeof parsed === 'object' && !Array.isArray(parsed),
      'Config error: additionalParameters.claims must be a JSON object, such as \'{"id_token":{"acr":null}}\''
    );
  }
};

// null means unset, like an absent value. Both native parsers treat any other string as Basic.
export const validateClientAuthMethod = (method: unknown): void => {
  check(
    method == null || method === 'basic' || method === 'post',
    `Config error: clientAuthMethod must be 'basic' or 'post', got ${JSON.stringify(method)}`
  );
};

// null means unset, as in 9.x; 0, NaN and Infinity are rejected (9.x let them through).
export const validateConnectionTimeoutSeconds = (timeout: unknown): void => {
  if (timeout == null) {
    return;
  }

  check(typeof timeout === 'number', 'Config error: connectionTimeoutSeconds must be a number');
  check(
    Number.isFinite(timeout) && timeout > 0,
    'Config error: connectionTimeoutSeconds must be a finite number greater than 0'
  );
};

const isStringArray = (value: unknown): boolean =>
  Array.isArray(value) && value.every(item => typeof item === 'string');

export const validateRedirectUrls = (redirectUrls: unknown): void => {
  check(isStringArray(redirectUrls), 'Config error: redirectUrls must be an Array of strings');
};

export const validateOptionalStringArray = (value: unknown, name: string): void => {
  check(
    value == null || isStringArray(value),
    `Config error: if provided, ${name} must be an Array of strings`
  );
};

export const validateOptionalString = (value: unknown, name: string): void => {
  check(
    value == null || typeof value === 'string',
    `Config error: if provided, ${name} must be a string`
  );
};

export const validateRefreshToken = (refreshToken: unknown): void => {
  check(refreshToken, 'Please pass in a refresh token');
};

export const validateIdToken = (idToken: unknown): void => {
  check(idToken, 'Please pass in the ID token');
};

export const validateTokenToRevoke = (tokenToRevoke: unknown): void => {
  check(tokenToRevoke, 'Please include the token to revoke');
};
