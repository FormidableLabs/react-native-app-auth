import { encodeBase64 } from './base64';
import { configurationError } from './errors';
import type { AppAuthError, BaseAuthConfiguration, RevokeConfiguration } from './types';
import {
  validateClientId,
  validateConfigurationObject,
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
// Native's fetch follows redirects and has no option to stop it, so only the first URL is checked.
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

export const revoke = async (
  config: BaseAuthConfiguration & {
    clientSecret?: string;
    dangerouslyAllowInsecureHttpRequests?: boolean;
  },
  revokeConfig: RevokeConfiguration
): Promise<Response> => {
  validateConfigurationObject(config, 'configuration');
  validateConfigurationObject(revokeConfig, 'revoke configuration');
  const {
    clientId,
    issuer,
    serviceConfiguration,
    clientSecret,
    dangerouslyAllowInsecureHttpRequests = false,
  } = config;
  const { tokenToRevoke, sendClientId = false, includeBasicAuth = false } = revokeConfig;
  validateTokenToRevoke(tokenToRevoke);
  validateClientId(clientId);
  validateIssuerOrServiceConfigurationRevocationEndpoint(issuer, serviceConfiguration);
  if (includeBasicAuth && typeof clientSecret !== 'string') {
    throw configurationError('Config error: includeBasicAuth needs a clientSecret string');
  }

  let revocationEndpoint: string;
  if (serviceConfiguration && serviceConfiguration.revocationEndpoint) {
    revocationEndpoint = serviceConfiguration.revocationEndpoint;
  } else {
    const discoveryUrl = `${issuer}/.well-known/openid-configuration`;
    assertAllowedScheme(discoveryUrl, dangerouslyAllowInsecureHttpRequests);
    const response = await fetch(discoveryUrl);
    const openidConfig: { revocation_endpoint?: string } = await response.json();

    if (!openidConfig.revocation_endpoint) {
      const error = new Error(
        'The openid config does not specify a revocation endpoint'
      ) as AppAuthError;
      error.code = 'service_configuration_fetch_error';
      throw error;
    }

    revocationEndpoint = openidConfig.revocation_endpoint;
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
  /**
    Identity Server insists on client_id being passed in the body,
    but Google does not. According to the spec, Google is right
    so defaulting to no client_id
    https://tools.ietf.org/html/rfc7009#section-2.1
  **/
  return await fetch(revocationEndpoint, {
    method: 'POST',
    headers,
    body: `token=${encodeFormComponent(tokenToRevoke)}${
      sendClientId ? `&client_id=${encodeFormComponent(clientId)}` : ''
    }`,
  }).catch((error: unknown) => {
    throw new Error('Failed to revoke token', { cause: error });
  });
};
