import { configurationError } from './errors';
import type { RevokeAuthConfiguration, RevokeConfiguration } from './types';
import {
  validateClientId,
  validateConfigurationObject,
  validateConnectionTimeoutSeconds,
  validateIssuerOrServiceConfigurationRevocationEndpoint,
  validateTokenToRevoke,
} from './validate';

// The rule the native connections apply to every URL, with the same messages: https always, http
// only with dangerouslyAllowInsecureHttpRequests, nothing else. JS checks the URLs it knows so a bad
// configuration rejects with configuration_error; native refuses a discovered endpoint itself.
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

// AppAuth appends the path to the issuer on both platforms, so one trailing slash is not doubled.
const discoveryUrl = (issuer: string): string =>
  `${issuer.endsWith('/') ? issuer : `${issuer}/`}.well-known/openid-configuration`;

/** The checks `revoke` runs before it calls native; each throws `configuration_error`. */
export const validateRevoke = (
  config: RevokeAuthConfiguration,
  revokeConfig: RevokeConfiguration
): void => {
  validateConfigurationObject(config, 'configuration');
  validateConfigurationObject(revokeConfig, 'revoke configuration');
  const { clientId, issuer, serviceConfiguration, clientSecret, connectionTimeoutSeconds } = config;
  const allowInsecureHttp = config.dangerouslyAllowInsecureHttpRequests ?? false;
  validateTokenToRevoke(revokeConfig.tokenToRevoke);
  validateClientId(clientId);
  validateIssuerOrServiceConfigurationRevocationEndpoint(issuer, serviceConfiguration);
  validateConnectionTimeoutSeconds(connectionTimeoutSeconds);
  if (revokeConfig.includeBasicAuth && typeof clientSecret !== 'string') {
    throw configurationError('Config error: includeBasicAuth needs a clientSecret string');
  }
  const revocationEndpoint = serviceConfiguration?.revocationEndpoint;
  assertAllowedScheme(
    revocationEndpoint ? revocationEndpoint : discoveryUrl(issuer as string),
    allowInsecureHttp
  );
};
