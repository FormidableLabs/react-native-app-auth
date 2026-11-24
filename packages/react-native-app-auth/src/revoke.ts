import { encodeBase64 } from './base64';
import { DEFAULT_TIMEOUT_ANDROID, SECOND_IN_MS } from './constants';
import { configurationError } from './errors';
import type {
  AppAuthError,
  AppAuthErrorCode,
  RevokeAuthConfiguration,
  RevokeConfiguration,
} from './types';
import {
  validateClientId,
  validateConfigurationObject,
  validateConnectionTimeoutSeconds,
  validateIssuerOrServiceConfigurationRevocationEndpoint,
  validateTokenToRevoke,
} from './validate';

// application/x-www-form-urlencoded, as AppAuth encodes on both platforms: everything except
// A-Z a-z 0-9 * - . _ is percent-encoded from UTF-8, and a space becomes +.
const encodeFormComponent = (value: string): string =>
  encodeURIComponent(value)
    .replace(
      /[!'()~]/g,
      character =>
        `%${character
          .charCodeAt(0)
          .toString(16)
          .toUpperCase()}`
    )
    .replace(/%20/g, '+');

// The rule the native calls apply to every URL (Android's HttpConnectionBuilder, with the same
// messages): https always, http only with dangerouslyAllowInsecureHttpRequests, nothing else. React
// Native's fetch follows redirects and has no option to stop it (whatwg-fetch drops `redirect`, and
// neither native networking module takes one), so only the first URL is checked.
const assertAllowedScheme = (url: string, allowInsecureHttp: boolean): void => {
  const scheme = url.includes(':') ? url.split(':')[0]!.toLowerCase() : '';
  let message: string | undefined;
  if (scheme === 'http' && !allowInsecureHttp) {
    message = 'Only https connections are permitted; set dangerouslyAllowInsecureHttpRequests to allow http';
  } else if (scheme !== 'https' && scheme !== 'http') {
    message = 'Only http and https connections are permitted';
  }
  if (message) {
    throw configurationError(message);
  }
};

const codedError = (code: AppAuthErrorCode, message: string, cause?: unknown): AppAuthError => {
  const error = (cause === undefined ? new Error(message) : new Error(message, { cause })) as AppAuthError;
  error.code = code;
  return error;
};

// AppAuth appends the path to the issuer on both platforms, so one trailing slash is not doubled.
const discoveryUrl = (issuer: string): string =>
  `${issuer.endsWith('/') ? issuer : `${issuer}/`}.well-known/openid-configuration`;

type Step = { name: string; code: AppAuthErrorCode; timeoutSeconds: number };

// One request with its own timeout, as each native connection has. React Native's fetch has none on
// Android (OkHttp's timeouts are 0), so the abort is the only bound there.
const send = async (
  url: string,
  init: Omit<RequestInit, 'signal'>,
  { name, code, timeoutSeconds }: Step
): Promise<Response> => {
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), timeoutSeconds * SECOND_IN_MS);
  try {
    return await fetch(url, { ...init, signal: controller.signal });
  } catch (error) {
    throw controller.signal.aborted
      ? codedError(code, `${name} timed out after ${timeoutSeconds} seconds`)
      : codedError(code, `${name} request failed`, error);
  } finally {
    clearTimeout(timer);
  }
};

const discoverRevocationEndpoint = async (issuer: string, step: Step): Promise<string> => {
  const response = await send(discoveryUrl(issuer), {}, step);
  if (!response.ok) {
    throw codedError(step.code, `Discovery failed with HTTP status ${response.status}`);
  }
  let openidConfig: { revocation_endpoint?: unknown };
  try {
    openidConfig = await response.json();
  } catch (error) {
    throw codedError(step.code, 'The discovery document is not valid JSON', error);
  }
  if (typeof openidConfig?.revocation_endpoint !== 'string' || !openidConfig.revocation_endpoint) {
    throw codedError(step.code, 'The openid config does not specify a revocation endpoint');
  }
  return openidConfig.revocation_endpoint;
};

/**
 * Revokes a token (RFC 7009) with `fetch`. Resolves when the endpoint answers 2xx; rejects with
 * `revoke_failed` for any other status, a network failure or the timeout, with
 * `service_configuration_fetch_error` when discovery fails, and with `configuration_error` for
 * invalid input.
 */
export const revoke = async (
  config: RevokeAuthConfiguration,
  revokeConfig: RevokeConfiguration
): Promise<void> => {
  validateConfigurationObject(config, 'configuration');
  validateConfigurationObject(revokeConfig, 'revoke configuration');
  const {
    clientId,
    issuer,
    serviceConfiguration,
    clientSecret,
    dangerouslyAllowInsecureHttpRequests = false,
    connectionTimeoutSeconds,
  } = config;
  const { tokenToRevoke, sendClientId = false, includeBasicAuth = false } = revokeConfig;
  validateTokenToRevoke(tokenToRevoke);
  validateClientId(clientId);
  validateIssuerOrServiceConfigurationRevocationEndpoint(issuer, serviceConfiguration);
  validateConnectionTimeoutSeconds(connectionTimeoutSeconds);
  if (includeBasicAuth && typeof clientSecret !== 'string') {
    throw configurationError('Config error: includeBasicAuth needs a clientSecret string');
  }
  const timeoutSeconds = connectionTimeoutSeconds ?? DEFAULT_TIMEOUT_ANDROID;

  let revocationEndpoint: string;
  if (serviceConfiguration && serviceConfiguration.revocationEndpoint) {
    revocationEndpoint = serviceConfiguration.revocationEndpoint;
  } else {
    const issuerUrl = issuer as string;
    assertAllowedScheme(discoveryUrl(issuerUrl), dangerouslyAllowInsecureHttpRequests);
    revocationEndpoint = await discoverRevocationEndpoint(issuerUrl, {
      name: 'Discovery',
      code: 'service_configuration_fetch_error',
      timeoutSeconds,
    });
  }
  assertAllowedScheme(revocationEndpoint, dangerouslyAllowInsecureHttpRequests);

  const headers: Record<string, string> = {
    'Content-Type': 'application/x-www-form-urlencoded',
  };
  if (includeBasicAuth) {
    // RFC 6749 section 2.3.1, built as AppAuth builds the token endpoint's header, so one client
    // presents the same credentials to both endpoints.
    headers.Authorization = `Basic ${encodeBase64(
      `${encodeFormComponent(clientId)}:${encodeFormComponent(clientSecret as string)}`
    )}`;
  }
  // RFC 7009 section 2.1 does not require client_id in the body; some servers (Identity Server)
  // do, so it is sent only on request.
  const response = await send(
    revocationEndpoint,
    {
      method: 'POST',
      headers,
      body: `token=${encodeFormComponent(tokenToRevoke)}${
        sendClientId ? `&client_id=${encodeFormComponent(clientId)}` : ''
      }`,
    },
    { name: 'Token revocation', code: 'revoke_failed', timeoutSeconds }
  );
  if (!response.ok) {
    throw codedError('revoke_failed', `Token revocation failed with HTTP status ${response.status}`);
  }
};
