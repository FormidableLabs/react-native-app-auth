/**
 * Base64 for revoke's Basic auth header: react-native-base64 0.0.2's `encode`, ported so the
 * package has no runtime dependency that ships ES-module source. Output is identical for every
 * input, quirks included (src/__tests__/base64.spec.ts compares the two): it encodes UTF-16 code
 * units rather than UTF-8 bytes, so it matches standard base64 only for Latin-1 text, characters
 * above U+00FF come out lossy, and an empty string encodes as `AA==`.
 */
/* eslint-disable no-bitwise -- base64 is bit arithmetic */
const KEY = 'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/=';

export const encodeBase64 = (input: string): string => {
  let output = '';
  let i = 0;

  do {
    const chr1 = input.charCodeAt(i++);
    const chr2 = input.charCodeAt(i++);
    const chr3 = input.charCodeAt(i++);

    // Past the end of the input charCodeAt returns NaN, which the bitwise operators read as 0.
    const enc1 = chr1 >> 2;
    const enc2 = ((chr1 & 3) << 4) | (chr2 >> 4);
    let enc3 = ((chr2 & 15) << 2) | (chr3 >> 6);
    let enc4 = chr3 & 63;

    if (Number.isNaN(chr2)) {
      enc3 = enc4 = 64;
    } else if (Number.isNaN(chr3)) {
      enc4 = 64;
    }

    output += KEY.charAt(enc1) + KEY.charAt(enc2) + KEY.charAt(enc3) + KEY.charAt(enc4);
  } while (i < input.length);

  return output;
};
