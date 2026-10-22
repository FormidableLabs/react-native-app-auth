import invariant from 'invariant';
import base64 from 'react-native-base64';
import type { BaseAuthConfiguration, RevokeConfiguration } from './types';
import {
  validateClientId,
  validateIssuerOrServiceConfigurationRevocationEndpoint,
  validateTokenToRevoke,
} from './validate';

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
    headers.Authorization = `Basic ${base64.encode(`${clientId}:${clientSecret}`)}`;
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
  }).catch(error => {
    // 9.x passes the caught error as the options argument; kept as is for now.
    throw new Error('Failed to revoke token', error);
  });
};
