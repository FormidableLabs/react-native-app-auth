/**
 * Standard base64 (RFC 4648, with padding) of a string's UTF-8 bytes, for revoke's Basic auth
 * header. In-house so the package needs neither a runtime dependency nor `btoa`/`TextEncoder`. A
 * lone UTF-16 surrogate becomes U+FFFD, as `TextEncoder` and Node's `Buffer` encode it.
 */
/* eslint-disable no-bitwise -- UTF-8 and base64 are bit arithmetic */
const KEY = 'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/';

const utf8Bytes = (input: string): number[] => {
  const bytes: number[] = [];
  for (let i = 0; i < input.length; i++) {
    let point = input.charCodeAt(i);
    if (point >= 0xd800 && point <= 0xdbff) {
      const next = input.charCodeAt(i + 1);
      if (next >= 0xdc00 && next <= 0xdfff) {
        point = 0x10000 + ((point - 0xd800) << 10) + (next - 0xdc00);
        i++;
      } else {
        point = 0xfffd;
      }
    } else if (point >= 0xdc00 && point <= 0xdfff) {
      point = 0xfffd;
    }

    if (point < 0x80) {
      bytes.push(point);
    } else if (point < 0x800) {
      bytes.push(0xc0 | (point >> 6), 0x80 | (point & 63));
    } else if (point < 0x10000) {
      bytes.push(0xe0 | (point >> 12), 0x80 | ((point >> 6) & 63), 0x80 | (point & 63));
    } else {
      bytes.push(
        0xf0 | (point >> 18),
        0x80 | ((point >> 12) & 63),
        0x80 | ((point >> 6) & 63),
        0x80 | (point & 63)
      );
    }
  }
  return bytes;
};

export const encodeBase64 = (input: string): string => {
  const bytes = utf8Bytes(input);
  let output = '';

  for (let i = 0; i < bytes.length; i += 3) {
    const byte1 = bytes[i]!;
    const byte2 = bytes[i + 1];
    const byte3 = bytes[i + 2];

    output += KEY.charAt(byte1 >> 2);
    output += KEY.charAt(((byte1 & 3) << 4) | ((byte2 ?? 0) >> 4));
    output += byte2 === undefined ? '=' : KEY.charAt(((byte2 & 15) << 2) | ((byte3 ?? 0) >> 6));
    output += byte3 === undefined ? '=' : KEY.charAt(byte3 & 63);
  }

  return output;
};
