import { encodeBase64 } from '../base64';

// Standard base64 of the UTF-8 bytes; a lone surrogate is encoded as U+FFFD.
const vectors: Array<[string, string]> = [
  ['', ''],
  ['f', 'Zg=='],
  ['fo', 'Zm8='],
  ['foo', 'Zm9v'],
  ['foob', 'Zm9vYg=='],
  ['fixture-client:fixture-secret', 'Zml4dHVyZS1jbGllbnQ6Zml4dHVyZS1zZWNyZXQ='],
  ['café', 'Y2Fmw6k='],
  ['ÿ\u0000', 'w78A'],
  ['ł', 'xYI='],
  ['日本', '5pel5pys'],
  ['😀', '8J+YgA=='],
  ['\ud800x', '77+9eA=='],
  ['x\udc00', 'eO+/vQ=='],
];

// Seeded so a failure reproduces; mulberry32.
/* eslint-disable no-bitwise -- a PRNG is bit arithmetic */
const createRandom = (seed: number) => {
  let state = seed;
  return () => {
    state = (state + 0x6d2b79f5) | 0;
    let t = Math.imul(state ^ (state >>> 15), 1 | state);
    t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t;
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
};

type Random = () => number;
const integer = (random: Random, min: number, max: number) =>
  min + Math.floor(random() * (max - min + 1));

// One generator per kind of input; each draws 0 to 24 characters, so every length mod 3 occurs.
const characters: Record<string, (random: Random) => string> = {
  ascii: random => String.fromCharCode(integer(random, 0x20, 0x7e)),
  latin1: random => String.fromCharCode(integer(random, 0x00, 0xff)),
  // Any UTF-16 code unit, lone surrogates included.
  codeUnit: random => String.fromCharCode(integer(random, 0x0000, 0xffff)),
  astral: random => String.fromCodePoint(integer(random, 0x10000, 0x10ffff)),
};
const kinds = [...Object.keys(characters), 'mixed'];

const randomString = (random: Random, kind: string) => {
  const length = integer(random, 0, 24);
  let value = '';
  while (value.length < length) {
    const pick =
      kind === 'mixed' ? Object.values(characters)[integer(random, 0, 3)]! : characters[kind]!;
    value += pick(random);
  }
  return value;
};

describe('encodeBase64', () => {
  it.each(vectors)('encodes %j as %j', (input, expected) => {
    expect(encodeBase64(input)).toBe(expected);
  });

  it('matches the UTF-8 base64 of Node for 600 random strings', () => {
    const seed = 0x0c1b64;
    const random = createRandom(seed);
    const mismatches: Array<{ seed: number; index: number; input: string }> = [];

    for (let index = 0; index < 600; index++) {
      const input = randomString(random, kinds[index % kinds.length]!);
      if (encodeBase64(input) !== Buffer.from(input, 'utf8').toString('base64')) {
        mismatches.push({ seed, index, input });
      }
    }

    expect(mismatches).toEqual([]);
  });
});
