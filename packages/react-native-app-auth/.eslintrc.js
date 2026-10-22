module.exports = {
  root: true,
  extends: ['@react-native'],
  // Anchored, so plugin/src/android and plugin/src/ios are still linted.
  ignorePatterns: ['/lib/', '/plugin/build/', '/android/', '/ios/', 'node_modules/'],
  overrides: [
    {
      // Compile-only fixtures: their values exist to be type-checked.
      files: ['type-tests/**/*.ts'],
      rules: { '@typescript-eslint/no-unused-vars': 'off' },
    },
  ],
};
