import invariant from 'invariant';
import { encodeBase64 } from './base64';
import type { BaseAuthConfiguration, RevokeConfiguration } from './types';
import {
  validateClientId,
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

export const revoke = async (
  {
    clientId,
    issuer,
    serviceConfiguration,
    clientSecret,
  }: BaseAuthConfiguration & { clientSecret?: string },
  { tokenToRevoke, sendClientId = false, includeBasicAuth = false }: RevokeConfiguration
): Promise<Response> => {
  validateTokenToRevoke(tokenToRevoke);
  validateClientId(clientId);
  validateIssuerOrServiceConfigurationRevocationEndpoint(issuer, serviceConfiguration);
  // Checked before any request; inside the async function, so it rejects rather than throws.
  invariant(
    !includeBasicAuth || typeof clientSecret === 'string',
    'Config error: includeBasicAuth needs a clientSecret string'
  );

  let revocationEndpoint: string;
  if (serviceConfiguration && serviceConfiguration.revocationEndpoint) {
    revocationEndpoint = serviceConfiguration.revocationEndpoint;
  } else {
    const response = await fetch(`${issuer}/.well-known/openid-configuration`);
    const openidConfig: { revocation_endpoint?: string } = await response.json();

    invariant(
      openidConfig.revocation_endpoint,
      'The openid config does not specify a revocation endpoint'
    );

    revocationEndpoint = openidConfig.revocation_endpoint;
  }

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
