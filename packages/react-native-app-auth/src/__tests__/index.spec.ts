import {
  authorize,
  cancel,
  refresh,
  register,
  logout,
  DEFAULT_TIMEOUT_IOS,
  DEFAULT_TIMEOUT_ANDROID,
  SECOND_IN_MS,
} from '../index';
import type { AuthConfiguration, RegistrationConfiguration } from '../types';
import { completeResult, unchecked } from './helpers';

jest.mock('react-native', () => {
  const RNAppAuth = {
    registerClient: jest.fn(),
    authorize: jest.fn(),
    refresh: jest.fn(),
    logout: jest.fn(),
    cancel: jest.fn(),
    revoke: jest.fn(),
  };
  return {
    TurboModuleRegistry: {
      get: jest.fn((name: string) => (name === 'RNAppAuth' ? RNAppAuth : null)),
    },
    Platform: {
      OS: 'ios',
    },
  };
});

describe('AppAuth', () => {
  let mockRegister: jest.Mock;
  let mockAuthorize: jest.Mock;
  let mockRefresh: jest.Mock;
  let mockLogout: jest.Mock;

  beforeAll(() => {
    const nativeModule = require('react-native').TurboModuleRegistry.get('RNAppAuth');

    mockRegister = nativeModule.registerClient;
    mockRegister.mockReturnValue(completeResult);

    mockAuthorize = nativeModule.authorize;
    mockAuthorize.mockReturnValue(completeResult);

    mockRefresh = nativeModule.refresh;
    mockRefresh.mockReturnValue(completeResult);

    mockLogout = nativeModule.logout;
    mockLogout.mockReturnValue('LOGOUT');
  });

  const TIMEOUT_SEC = 5;

  const config: AuthConfiguration = unchecked({
    issuer: 'test-issuer',
    redirectUrl: 'test-redirectUrl',
    clientId: 'test-clientId',
    clientSecret: 'test-clientSecret',
    additionalParameters: { hello: 'world' },
    clientAuthMethod: 'post',
    serviceConfiguration: null,
    scopes: ['my-scope'],
    useNonce: true,
    usePKCE: true,
    customHeaders: null,
    additionalHeaders: { header: 'value' },
    connectionTimeoutSeconds: TIMEOUT_SEC,
    skipCodeExchange: false,
    iosCustomBrowser: 'safari',
    iosPrefersEphemeralSession: true,
    androidAllowCustomBrowsers: ['chrome'],
    androidTrustedWebActivity: false,
    androidPrefersEphemeralSession: true,
  });

  const registerConfig: RegistrationConfiguration = unchecked({
    issuer: 'test-issuer',
    redirectUrls: ['test-redirectUrl'],
    responseTypes: ['code'],
    grantTypes: ['authorization_code'],
    subjectType: 'public',
    tokenEndpointAuthMethod: 'client_secret_post',
    additionalParameters: {},
    additionalHeaders: { header: 'value' },
    serviceConfiguration: null,
    connectionTimeoutSeconds: TIMEOUT_SEC,
  });

  // The request objects sent to the TurboModule (src/requests.ts): the same object on both
  // platforms. Timeouts stay in seconds; each native module applies its default and Android
  // converts to milliseconds (covered by the native parser tests).
  const registerRequest = (overrides: object = {}) => ({
    issuer: registerConfig.issuer,
    serviceConfiguration: registerConfig.serviceConfiguration,
    additionalHeaders: registerConfig.additionalHeaders,
    connectionTimeoutSeconds: registerConfig.connectionTimeoutSeconds,
    dangerouslyAllowInsecureHttpRequests: false,
    redirectUrls: registerConfig.redirectUrls,
    responseTypes: registerConfig.responseTypes,
    grantTypes: registerConfig.grantTypes,
    subjectType: registerConfig.subjectType,
    tokenEndpointAuthMethod: registerConfig.tokenEndpointAuthMethod,
    additionalParameters: registerConfig.additionalParameters,
    ...overrides,
  });

  const authorizeRequest = (overrides: object = {}) => ({
    issuer: config.issuer,
    serviceConfiguration: config.serviceConfiguration,
    customHeaders: config.customHeaders,
    additionalHeaders: config.additionalHeaders,
    connectionTimeoutSeconds: config.connectionTimeoutSeconds,
    dangerouslyAllowInsecureHttpRequests: false,
    clientId: config.clientId,
    clientSecret: config.clientSecret,
    redirectUrl: config.redirectUrl,
    scopes: config.scopes,
    additionalParameters: config.additionalParameters,
    useNonce: config.useNonce,
    usePKCE: config.usePKCE,
    clientAuthMethod: config.clientAuthMethod,
    skipCodeExchange: config.skipCodeExchange,
    iosCustomBrowser: config.iosCustomBrowser,
    iosPrefersEphemeralSession: config.iosPrefersEphemeralSession,
    androidAllowCustomBrowsers: config.androidAllowCustomBrowsers,
    androidTrustedWebActivity: config.androidTrustedWebActivity,
    androidPrefersEphemeralSession: config.androidPrefersEphemeralSession,
    androidUseAuthTab: true,
    ...overrides,
  });

  const refreshToken = 'abc-token';

  const refreshRequest = (overrides: object = {}) => ({
    issuer: config.issuer,
    serviceConfiguration: config.serviceConfiguration,
    customHeaders: config.customHeaders,
    additionalHeaders: config.additionalHeaders,
    connectionTimeoutSeconds: config.connectionTimeoutSeconds,
    dangerouslyAllowInsecureHttpRequests: false,
    clientId: config.clientId,
    clientSecret: config.clientSecret,
    redirectUrl: config.redirectUrl,
    refreshToken,
    scopes: config.scopes,
    additionalParameters: config.additionalParameters,
    clientAuthMethod: config.clientAuthMethod,
    iosCustomBrowser: config.iosCustomBrowser,
    androidAllowCustomBrowsers: config.androidAllowCustomBrowsers,
    ...overrides,
  });

  const logoutRequest = (overrides: object = {}) => ({
    issuer: config.issuer,
    serviceConfiguration: config.serviceConfiguration,
    idToken: '_token_',
    postLogoutRedirectUrl: '_redirect_',
    additionalParameters: config.additionalParameters,
    dangerouslyAllowInsecureHttpRequests: false,
    iosCustomBrowser: config.iosCustomBrowser,
    iosPrefersEphemeralSession: config.iosPrefersEphemeralSession,
    androidAllowCustomBrowsers: config.androidAllowCustomBrowsers,
    androidPrefersEphemeralSession: config.androidPrefersEphemeralSession,
    androidUseAuthTab: true,
    ...overrides,
  });

  it('keeps the 9.x timeout constants exported', () => {
    expect([DEFAULT_TIMEOUT_IOS, DEFAULT_TIMEOUT_ANDROID, SECOND_IN_MS]).toStrictEqual([60, 15, 1000]);
  });

  describe('register', () => {
    beforeEach(() => {
      mockRegister.mockReset().mockReturnValue(completeResult);
      mockAuthorize.mockReset().mockReturnValue(completeResult);
      mockRefresh.mockReset().mockReturnValue(completeResult);
      mockLogout.mockReset();
    });

    it('rejects when issuer is not a string and serviceConfiguration is not passed', async () => {
      await expect(
        register(unchecked({ ...registerConfig, issuer: () => ({}) }))
      ).rejects.toThrow('Config error: you must provide either an issuer or a registration endpoint');
    });

    it('rejects an empty registrationEndpoint without an issuer', async () => {
      await expect(
        register(unchecked({
          ...registerConfig,
          issuer: undefined,
          serviceConfiguration: { registrationEndpoint: '' },
        }))
      ).rejects.toMatchObject({
        code: 'configuration_error',
        message: 'Config error: you must provide either an issuer or a registration endpoint',
      });
      expect(mockRegister).not.toHaveBeenCalled();
    });

    it('rejects when serviceConfiguration does not have registrationEndpoint and issuer is not passed', async () => {
      await expect(
        register(unchecked({
          ...registerConfig,
          issuer: undefined,
          serviceConfiguration: { authorizationEndpoint: '' },
        }))
      ).rejects.toThrow('Config error: you must provide either an issuer or a registration endpoint');
    });

    it('rejects when redirectUrls is not an Array', async () => {
      await expect(
        register(unchecked({ ...registerConfig, redirectUrls: 'test-url' }))
      ).rejects.toThrow('Config error: redirectUrls must be an Array of strings');
    });

    it('rejects when redirectUrls does not contain strings', async () => {
      await expect(
        register(unchecked({ ...registerConfig, redirectUrls: [null] }))
      ).rejects.toThrow('Config error: redirectUrls must be an Array of strings');
    });

    it('rejects when responseTypes is not an Array', async () => {
      await expect(
        register(unchecked({ ...registerConfig, responseTypes: 'test-type' }))
      ).rejects.toThrow('Config error: if provided, responseTypes must be an Array of strings');
    });

    it('rejects when responseTypes does not contain strings', async () => {
      await expect(
        register(unchecked({ ...registerConfig, responseTypes: [null] }))
      ).rejects.toThrow('Config error: if provided, responseTypes must be an Array of strings');
    });

    it('rejects when grantTypes is not an Array', async () => {
      await expect(
        register(unchecked({ ...registerConfig, grantTypes: 'test-type' }))
      ).rejects.toThrow('Config error: if provided, grantTypes must be an Array of strings');
    });

    it('rejects when grantTypes does not contain strings', async () => {
      await expect(
        register(unchecked({ ...registerConfig, grantTypes: [null] }))
      ).rejects.toThrow('Config error: if provided, grantTypes must be an Array of strings');
    });

    it('rejects when subjectType is not a string', async () => {
      await expect(
        register(unchecked({ ...registerConfig, subjectType: 7 }))
      ).rejects.toThrow('Config error: if provided, subjectType must be a string');
    });

    it('rejects when tokenEndpointAuthMethod is not a string', async () => {
      await expect(
        register(unchecked({ ...registerConfig, tokenEndpointAuthMethod: () => 'test-method' }))
      ).rejects.toThrow('Config error: if provided, tokenEndpointAuthMethod must be a string');
    });

    it('accepts customHeaders with no groups, as no custom headers', async () => {
      await register({ ...registerConfig, customHeaders: {} });
      expect(mockRegister).toHaveBeenCalledWith(expect.objectContaining({ customHeaders: {} }));
    });

    it('rejects when customHeaders has too many keys', async () => {
      await expect(
        register(unchecked({
          ...registerConfig,
          customHeaders: {
            register: { toto: 'titi' },
            authorize: { toto: 'titi' },
            unknownKey: { toto: 'titi' },
          },
        }))
      ).rejects.toThrow();
    });

    it('rejects when customHeaders has unknown keys', async () => {
      await expect(
        register(unchecked({
          ...registerConfig,
          customHeaders: {
            reg: { toto: 'titi' },
            authorize: { toto: 'titi' },
          },
        }))
      ).rejects.toThrow();
      await expect(
        register(unchecked({
          ...registerConfig,
          customHeaders: {
            reg: { toto: 'titi' },
          },
        }))
      ).rejects.toThrow();
    });

    it('rejects when customHeaders values arent Record<string,string>', async () => {
      await expect(
        register(unchecked({
          ...registerConfig,
          customHeaders: {
            register: { toto: {} },
          },
        }))
      ).rejects.toThrow();
    });

    it('rejects when connectionTimeoutSeconds value isnt a number', async () => {
      await expect(
        register(unchecked({
          ...registerConfig,
          connectionTimeoutSeconds: 'blah',
        }))
      ).rejects.toThrow('Config error: connectionTimeoutSeconds must be a number');
    });

    it('calls the native wrapper with the correct args on iOS', () => {
      register(registerConfig);
      expect(mockRegister).toHaveBeenCalledWith(registerRequest());
    });

    describe('iOS-specific', () => {
      beforeEach(() => {
        require('react-native').Platform.OS = 'ios';
      });

      describe('connectionTimeoutSeconds parameter', () => {
        it('calls the native wrapper with the non-converted value', () => {
          register(registerConfig);
          expect(mockRegister).toHaveBeenCalledWith(registerRequest());
        });

        it('leaves connectionTimeoutSeconds out when it is undefined, so native applies its default', () => {
          // eslint-disable-next-line @typescript-eslint/no-unused-vars
          const { connectionTimeoutSeconds, ...configValues } = registerConfig;
          register(configValues);
          expect(mockRegister).toHaveBeenCalledWith(registerRequest({ connectionTimeoutSeconds: undefined }));
          expect(mockRegister.mock.calls[0][0]).not.toHaveProperty('connectionTimeoutSeconds');
        });
      });

      describe('additionalHeaders parameter', () => {
        it('calls the native wrapper with additional headers', () => {
          const additionalHeaders = { header: 'value' };
          register({ ...registerConfig, additionalHeaders });
          expect(mockRegister).toHaveBeenCalledWith(registerRequest({ additionalHeaders }));
        });

        it('rejects when values are not Record<string,string>', async () => {
          await expect(
            register(unchecked({
              ...registerConfig,
              additionalHeaders: {
                notString: {},
              },
            }))
          ).rejects.toThrow();
        });
      });
    });

    describe('Android-specific', () => {
      beforeEach(() => {
        require('react-native').Platform.OS = 'android';
      });

      afterEach(() => {
        require('react-native').Platform.OS = 'ios';
      });

      describe('connectionTimeoutSeconds parameter', () => {
        it('calls the native wrapper with the value in seconds, which Android converts to milliseconds', () => {
          register(registerConfig);
          expect(mockRegister).toHaveBeenCalledWith(registerRequest());
        });

        it('leaves connectionTimeoutSeconds out when it is undefined, so native applies its default', () => {
          // eslint-disable-next-line @typescript-eslint/no-unused-vars
          const { connectionTimeoutSeconds, ...configValues } = registerConfig;
          register(configValues);
          expect(mockRegister).toHaveBeenCalledWith(registerRequest({ connectionTimeoutSeconds: undefined }));
          expect(mockRegister.mock.calls[0][0]).not.toHaveProperty('connectionTimeoutSeconds');
        });
      });

      describe('dangerouslyAllowInsecureHttpRequests parameter', () => {
        it('calls the native wrapper with default value `false`', () => {
          register(registerConfig);
          expect(mockRegister).toHaveBeenCalledWith(registerRequest({ dangerouslyAllowInsecureHttpRequests: false }));
        });

        it('calls the native wrapper with passed value `false`', () => {
          register({ ...registerConfig, dangerouslyAllowInsecureHttpRequests: false });
          expect(mockRegister).toHaveBeenCalledWith(registerRequest({ dangerouslyAllowInsecureHttpRequests: false }));
        });

        it('calls the native wrapper with passed value `true`', () => {
          register({ ...registerConfig, dangerouslyAllowInsecureHttpRequests: true });
          expect(mockRegister).toHaveBeenCalledWith(registerRequest({ dangerouslyAllowInsecureHttpRequests: true }));
        });
      });

      describe('customHeaders parameter', () => {
        it('calls the native wrapper with headers', () => {
          const customTokenHeaders = { Authorization: 'Basic someBase64Value' };
          const customAuthorizeHeaders = { Authorization: 'Basic someOtherBase64Value' };
          const customRegisterHeaders = { Authorization: 'Basic some3rdBase64Value' };
          const customHeaders = {
            token: customTokenHeaders,
            authorize: customAuthorizeHeaders,
            register: customRegisterHeaders,
          };
          register({ ...registerConfig, customHeaders });
          expect(mockRegister).toHaveBeenCalledWith(registerRequest({ customHeaders }));
        });
      });
    });
  });

  describe('authorize', () => {
    beforeEach(() => {
      mockRegister.mockReset().mockReturnValue(completeResult);
      mockAuthorize.mockReset().mockReturnValue(completeResult);
      mockRefresh.mockReset().mockReturnValue(completeResult);
      mockLogout.mockReset();
    });

    it('rejects when issuer is not a string and serviceConfiguration is not passed', async () => {
      await expect(
        authorize(unchecked({ ...config, issuer: () => ({}) }))
      ).rejects.toThrow('Config error: you must provide either an issuer or a service endpoints');
    });

    it('rejects an empty authorizationEndpoint or tokenEndpoint without an issuer', async () => {
      for (const serviceConfiguration of [
        { authorizationEndpoint: '', tokenEndpoint: 'https://test.com/token' },
        { authorizationEndpoint: 'https://test.com/authorize', tokenEndpoint: '' },
      ]) {
        await expect(
          authorize(unchecked({ ...config, issuer: undefined, serviceConfiguration }))
        ).rejects.toMatchObject({
          code: 'configuration_error',
          message: 'Config error: you must provide either an issuer or a service endpoints',
        });
      }
      expect(mockAuthorize).not.toHaveBeenCalled();
    });

    it('rejects when serviceConfiguration does not have tokenEndpoint and issuer is not passed', async () => {
      await expect(
        authorize(unchecked({
          ...config,
          issuer: undefined,
          serviceConfiguration: { authorizationEndpoint: '' },
        }))
      ).rejects.toThrow('Config error: you must provide either an issuer or a service endpoints');
    });

    it('rejects when redirectUrl is not a string', async () => {
      await expect(
        authorize(unchecked({ ...config, redirectUrl: {} }))
      ).rejects.toThrow('Config error: redirectUrl must be a string');
    });

    it('rejects when clientId is not a string', async () => {
      await expect(
        authorize(unchecked({ ...config, clientId: 123 }))
      ).rejects.toThrow('Config error: clientId must be a string');
    });

    it('accepts customHeaders with no groups, as no custom headers', async () => {
      await authorize({ ...config, customHeaders: {} });
      expect(mockAuthorize).toHaveBeenCalledWith(expect.objectContaining({ customHeaders: {} }));
    });

    it.each([5, [], true])('rejects customHeaders given as %j, which is not a map of groups', async customHeaders => {
      await expect(authorize(unchecked({ ...config, customHeaders }))).rejects.toThrow(
        'Config error: customHeaders type must be'
      );
      expect(mockAuthorize).not.toHaveBeenCalled();
    });

    it('rejects when customHeaders has too many keys', async () => {
      await expect(
        authorize(unchecked({
          ...config,
          customHeaders: {
            token: { toto: 'titi' },
            authorize: { toto: 'titi' },
            unknownKey: { toto: 'titi' },
          },
        }))
      ).rejects.toThrow();
    });

    it('rejects when customHeaders has unknown keys', async () => {
      await expect(
        authorize(unchecked({
          ...config,
          customHeaders: {
            tokn: { toto: 'titi' },
            authorize: { toto: 'titi' },
          },
        }))
      ).rejects.toThrow();
      await expect(
        authorize(unchecked({
          ...config,
          customHeaders: {
            tokn: { toto: 'titi' },
          },
        }))
      ).rejects.toThrow();
    });
    it('rejects when customHeaders values arent Record<string,string>', async () => {
      await expect(
        authorize(unchecked({
          ...config,
          customHeaders: {
            token: { toto: {} },
          },
        }))
      ).rejects.toThrow();
    });
    it('rejects when connectionTimeoutSeconds value isnt a number', async () => {
      await expect(
        authorize(unchecked({
          ...config,
          connectionTimeoutSeconds: 'blah',
        }))
      ).rejects.toThrow('Config error: connectionTimeoutSeconds must be a number');
    });

    describe('reserved additionalParameters', () => {
      // The library sends these itself. iOS would send a second copy (AppAuth appends) and Android's
      // AppAuth builder throws, so both platforms reject them before the native call.
      it.each(['client_id', 'redirect_uri', 'response_type', 'scope', 'code_challenge', 'code_challenge_method'])(
        'rejects %s on both platforms',
        async key => {
          for (const platform of ['ios', 'android']) {
            require('react-native').Platform.OS = platform;
            await expect(
              authorize({ ...config, additionalParameters: { prompt: 'login', [key]: 'x' } })
            ).rejects.toThrow(`Config error: additionalParameters cannot set "${key}"; the library sends it`);
          }
          require('react-native').Platform.OS = 'ios';
          expect(mockAuthorize).not.toHaveBeenCalled();
        }
      );

      it.each(['not json', '[]', '"text"', 'null', '7'])(
        'rejects additionalParameters.claims %j, which is no JSON object',
        async claims => {
          await expect(authorize({ ...config, additionalParameters: { claims } })).rejects.toThrow(
            'Config error: additionalParameters.claims must be a JSON object'
          );
          expect(mockAuthorize).not.toHaveBeenCalled();
        }
      );

      it('sends a JSON object claims and claims_locales as they are', () => {
        const additionalParameters = { claims: '{"id_token":{"acr":{"essential":true}}}', claims_locales: 'en fr' };
        authorize({ ...config, additionalParameters });
        expect(mockAuthorize).toHaveBeenCalledWith(authorizeRequest({ additionalParameters }));
      });

      it('keeps the documented state and nonce overrides and other parameters', () => {
        const additionalParameters = { state: 'app-state', nonce: 'app-nonce', prompt: 'login' as const, claims: '{}', Client_ID: 'x' };
        authorize({ ...config, additionalParameters });
        expect(mockAuthorize).toHaveBeenCalledWith(authorizeRequest({ additionalParameters }));
      });
    });

    describe('header names and values', () => {
      // Android's HttpURLConnection throws IllegalArgumentException for these, outside what
      // AppAuth's background tasks catch; iOS would hand them to URLSession.
      const badNames = ['Bad Name', 'X-Colon:', '', 'X-Ünicode', 'X-Line\r\nInjected', 'X(paren)'];
      const badValues = ['a\r\nInjected: 1', 'a\rb', 'a\nb', 'a\u0000b', 'a\u0001b', 'a\u001fb', 'a\u007fb', 'a\u0085b'];

      it.each(badNames)('rejects the customHeaders name %j', async name => {
        await expect(
          authorize({ ...config, customHeaders: { token: { [name]: 'value' } } })
        ).rejects.toThrow('Config error: header names must be HTTP tokens (RFC 9110)');
      });

      it.each(badValues)('rejects the customHeaders value %j', async value => {
        await expect(
          authorize({ ...config, customHeaders: { authorize: { 'X-Ok': value } } })
        ).rejects.toThrow('Config error: the value of header "X-Ok" contains a control character');
      });

      it.each(badNames)('rejects the additionalHeaders name %j', async name => {
        await expect(
          authorize({ ...config, additionalHeaders: { [name]: 'value' } })
        ).rejects.toThrow('Config error: header names must be HTTP tokens (RFC 9110)');
      });

      it.each(badValues)('rejects the additionalHeaders value %j', async value => {
        await expect(
          authorize({ ...config, additionalHeaders: { 'X-Ok': value } })
        ).rejects.toThrow('Config error: the value of header "X-Ok" contains a control character');
      });

      it('does not echo the header value in the error', async () => {
        await expect(
          authorize({ ...config, additionalHeaders: { Authorization: 'Bearer secret\n' } })
        ).rejects.toThrow(expect.objectContaining({ message: expect.not.stringContaining('secret') }));
      });

      it('accepts every token character in names, and tab, spaces and non-ASCII text in values', () => {
        const customHeaders = { token: { "!#$%&'*+-.^_`|~09AZaz": 'a\tb c', 'X-Tenant': 'café' } };
        const additionalHeaders = { 'X-Request-Id': ' padded\t' };
        authorize({ ...config, customHeaders, additionalHeaders });
        expect(mockAuthorize).toHaveBeenCalledWith(authorizeRequest({ customHeaders, additionalHeaders }));
      });

      it('checks the headers of register and refresh too', async () => {
        await expect(
          register({ ...registerConfig, additionalHeaders: { 'X-Ok': 'a\nb' } })
        ).rejects.toThrow('contains a control character');
        await expect(
          register({ ...registerConfig, customHeaders: { register: { 'Bad Name': 'v' } } })
        ).rejects.toThrow('header names must be HTTP tokens');
        await expect(
          refresh({ ...config, customHeaders: { token: { 'X-Ok': 'a\rb' } } }, { refreshToken })
        ).rejects.toThrow('contains a control character');
        await expect(
          refresh({ ...config, additionalHeaders: { 'Bad:Name': 'v' } }, { refreshToken })
        ).rejects.toThrow('header names must be HTTP tokens');
        expect(mockRegister).not.toHaveBeenCalled();
        expect(mockRefresh).not.toHaveBeenCalled();
      });
    });

    it('calls the native wrapper with the correct args on iOS', () => {
      authorize(config);
      expect(mockAuthorize).toHaveBeenCalledWith(authorizeRequest());
    });

    it('calls the native wrapper with the default value `false`, `true`, `true`', () => {
      authorize(unchecked({
        issuer: 'test-issuer',
        redirectUrl: 'test-redirectUrl',
        clientId: 'test-clientId',
        clientSecret: 'test-clientSecret',
        customHeaders: null,
        additionalParameters: null,
        serviceConfiguration: null,
        additionalHeaders: null,
        scopes: ['openid'],
      }));
      expect(mockAuthorize).toHaveBeenCalledWith({
        issuer: 'test-issuer',
        serviceConfiguration: null,
        customHeaders: null,
        additionalHeaders: null,
        dangerouslyAllowInsecureHttpRequests: false,
        clientId: 'test-clientId',
        clientSecret: 'test-clientSecret',
        redirectUrl: 'test-redirectUrl',
        scopes: ['openid'],
        additionalParameters: null,
        useNonce: true,
        usePKCE: true,
        clientAuthMethod: 'basic',
        skipCodeExchange: false,
        iosPrefersEphemeralSession: false,
        androidTrustedWebActivity: false,
        androidPrefersEphemeralSession: false,
        androidUseAuthTab: true,
      });
      expect(mockAuthorize.mock.calls[0][0]).not.toHaveProperty('connectionTimeoutSeconds');
    });

    it('exposes native auth errors without changing the message', async () => {
      const error: Error & { userInfo?: { nativeError: string } } = new Error('Network error');
      error.userInfo = {
        nativeError: 'Unacceptable certificate',
      };
      mockAuthorize.mockRejectedValue(error);

      await expect(authorize(config)).rejects.toMatchObject({
        message: 'Network error',
        nativeError: 'Unacceptable certificate',
      });
    });

    describe('iOS-specific', () => {
      beforeEach(() => {
        require('react-native').Platform.OS = 'ios';
      });

      describe('connectionTimeoutSeconds parameter', () => {
        it('calls the native wrapper with the non-converted value', () => {
          authorize(config);
          expect(mockAuthorize).toHaveBeenCalledWith(authorizeRequest());
        });
      });

      describe('additionalHeaders parameter', () => {
        it('calls the native wrapper with additional headers', () => {
          const additionalHeaders = { header: 'a-value' };
          authorize({ ...config, additionalHeaders });
          expect(mockAuthorize).toHaveBeenCalledWith(authorizeRequest({ additionalHeaders }));
        });

        it('rejects when values are not Record<string,string>', async () => {
          await expect(
            authorize(unchecked({
              ...config,
              additionalHeaders: {
                notString: {},
              },
            }))
          ).rejects.toThrow();
        });
      });

      describe('useNonce parameter', () => {
        it('calls the native wrapper with default value `true`', () => {
          authorize(config);
          expect(mockAuthorize).toHaveBeenCalledWith(authorizeRequest({ skipCodeExchange: false, useNonce: true, usePKCE: true }));
        });

        it('calls the native wrapper with passed value `false`', () => {
          authorize({ ...config, useNonce: false });
          expect(mockAuthorize).toHaveBeenCalledWith(authorizeRequest({ skipCodeExchange: false, useNonce: false, usePKCE: true }));
        });
      });

      describe('usePKCE parameter', () => {
        it('calls the native wrapper with default value `true`', () => {
          authorize(config);
          expect(mockAuthorize).toHaveBeenCalledWith(authorizeRequest({ usePKCE: true }));
        });

        it('calls the native wrapper with passed value `false`', () => {
          authorize({ ...config, usePKCE: false });
          expect(mockAuthorize).toHaveBeenCalledWith(authorizeRequest({ usePKCE: false }));
        });
      });
    });

    describe('Android-specific', () => {
      beforeEach(() => {
        require('react-native').Platform.OS = 'android';
      });

      describe('connectionTimeoutSeconds parameter', () => {
        it('calls the native wrapper with the value in seconds, which Android converts to milliseconds', () => {
          authorize(config);
          expect(mockAuthorize).toHaveBeenCalledWith(authorizeRequest());
        });
      });

      describe('dangerouslyAllowInsecureHttpRequests parameter', () => {
        it('calls the native wrapper with default value `false`', () => {
          authorize(config);
          expect(mockAuthorize).toHaveBeenCalledWith(authorizeRequest({ dangerouslyAllowInsecureHttpRequests: false }));
        });

        it('calls the native wrapper with passed value `false`', () => {
          authorize({ ...config, dangerouslyAllowInsecureHttpRequests: false });
          expect(mockAuthorize).toHaveBeenCalledWith(authorizeRequest({ skipCodeExchange: false, dangerouslyAllowInsecureHttpRequests: false }));
        });

        it('calls the native wrapper with passed value `true`', () => {
          authorize({ ...config, dangerouslyAllowInsecureHttpRequests: true });
          expect(mockAuthorize).toHaveBeenCalledWith(authorizeRequest({ skipCodeExchange: false, dangerouslyAllowInsecureHttpRequests: true }));
        });
      });
      describe('customHeaders parameter', () => {
        it('calls the native wrapper with headers', () => {
          const customTokenHeaders = { Authorization: 'Basic someBase64Value' };
          const customAuthorizeHeaders = { Authorization: 'Basic someOtherBase64Value' };
          const customRegisterHeaders = { Authorization: 'Basic some3rdBase64Value' };
          const customHeaders = {
            token: customTokenHeaders,
            authorize: customAuthorizeHeaders,
            register: customRegisterHeaders,
          };
          authorize({ ...config, customHeaders });
          expect(mockAuthorize).toHaveBeenCalledWith(authorizeRequest({ skipCodeExchange: false, customHeaders }));
        });
      });
    });
  });

  describe('refresh', () => {
    beforeEach(() => {
      mockRegister.mockReset().mockReturnValue(completeResult);
      mockAuthorize.mockReset().mockReturnValue(completeResult);
      mockRefresh.mockReset().mockReturnValue(completeResult);
      mockLogout.mockReset();
      require('react-native').Platform.OS = 'ios';
    });

    it('rejects when issuer is not a string and serviceConfiguration is not passed', async () => {
      await expect(
        refresh(unchecked({ ...config, issuer: () => ({}) }), { refreshToken })
      ).rejects.toThrow('Config error: you must provide either an issuer or a service endpoints');
    });

    it('rejects an empty tokenEndpoint without an issuer', async () => {
      await expect(
        refresh(
          unchecked({
            ...config,
            issuer: undefined,
            serviceConfiguration: { authorizationEndpoint: 'https://test.com/authorize', tokenEndpoint: '' },
          }),
          { refreshToken }
        )
      ).rejects.toMatchObject({
        code: 'configuration_error',
        message: 'Config error: you must provide either an issuer or a service endpoints',
      });
      expect(mockRefresh).not.toHaveBeenCalled();
    });

    it('rejects when serviceConfiguration does not have tokenEndpoint and issuer is not passed', async () => {
      await expect(
        refresh(
          unchecked({
            ...config,
            issuer: undefined,
            serviceConfiguration: { authorizationEndpoint: '' },
          }),
          { refreshToken }
        )
      ).rejects.toThrow('Config error: you must provide either an issuer or a service endpoints');
    });

    it('rejects when redirectUrl is not a string', async () => {
      await expect(
        refresh(unchecked({ ...config, redirectUrl: {} }), { refreshToken })
      ).rejects.toThrow('Config error: redirectUrl must be a string');
    });

    it('rejects when clientId is not a string', async () => {
      await expect(
        refresh(unchecked({ ...config, clientId: 123 }), { refreshToken })
      ).rejects.toThrow('Config error: clientId must be a string');
    });

    it('rejects when no refreshToken is passed in', async () => {
      await expect(
        refresh(config, unchecked({}))
      ).rejects.toThrow('Please pass in a refresh token');
    });
    it('rejects when connectionTimeoutSeconds value isnt a number', async () => {
      await expect(
        refresh(
          unchecked({
            ...config,
            connectionTimeoutSeconds: 'blah',
          }),
          { refreshToken }
        )
      ).rejects.toThrow('Config error: connectionTimeoutSeconds must be a number');
    });

    it('calls the native wrapper with the correct args on iOS', () => {
      refresh({ ...config }, { refreshToken });
      expect(mockRefresh).toHaveBeenCalledWith(refreshRequest());
    });

    describe('iOS-specific', () => {
      beforeEach(() => {
        require('react-native').Platform.OS = 'ios';
      });

      describe('connectionTimeoutSeconds parameter', () => {
        it('calls the native wrapper with the non-converted value', () => {
          refresh(config, { refreshToken });
          expect(mockRefresh).toHaveBeenCalledWith(refreshRequest());
        });
      });

      describe('additionalHeaders parameter', () => {
        it('calls the native wrapper with additional headers', () => {
          const additionalHeaders = { header: 'value' };
          refresh({ ...config, additionalHeaders }, { refreshToken });
          expect(mockRefresh).toHaveBeenCalledWith(refreshRequest({ additionalHeaders }));
        });

        it('rejects when values are not Record<string,string>', async () => {
          await expect(
            refresh(unchecked({ ...config, additionalHeaders: { notString: {} } }), { refreshToken })
          ).rejects.toThrow();
        });
      });
    });

    describe('Android-specific', () => {
      beforeEach(() => {
        require('react-native').Platform.OS = 'android';
      });

      describe('connectionTimeoutSeconds parameter', () => {
        it('calls the native wrapper with the value in seconds, which Android converts to milliseconds', () => {
          refresh(config, { refreshToken });
          expect(mockRefresh).toHaveBeenCalledWith(refreshRequest());
        });
      });

      describe(' dangerouslyAllowInsecureHttpRequests parameter', () => {
        it('calls the native wrapper with default value `false`', () => {
          refresh(config, { refreshToken });
          expect(mockRefresh).toHaveBeenCalledWith(refreshRequest({ dangerouslyAllowInsecureHttpRequests: false }));
        });

        it('calls the native wrapper with passed value `false`', () => {
          refresh({ ...config, dangerouslyAllowInsecureHttpRequests: false }, { refreshToken });
          expect(mockRefresh).toHaveBeenCalledWith(refreshRequest({ dangerouslyAllowInsecureHttpRequests: false }));
        });

        it('calls the native wrapper with passed value `true`', () => {
          refresh({ ...config, dangerouslyAllowInsecureHttpRequests: true }, { refreshToken });
          expect(mockRefresh).toHaveBeenCalledWith(refreshRequest({ dangerouslyAllowInsecureHttpRequests: true }));
        });
      });

      describe('customHeaders parameter', () => {
        it('calls the native wrapper with headers', () => {
          const customTokenHeaders = { Authorization: 'Basic someBase64Value' };
          const customAuthorizeHeaders = { Authorization: 'Basic someOtherBase64Value' };
          const customHeaders = { token: customTokenHeaders, authorize: customAuthorizeHeaders };
          refresh({ ...config, customHeaders }, { refreshToken });
          expect(mockRefresh).toHaveBeenCalledWith(refreshRequest({ customHeaders }));
        });
      });
    });
  });

  describe('end session', () => {
    beforeEach(() => {
      mockRegister.mockReset().mockReturnValue(completeResult);
      mockAuthorize.mockReset().mockReturnValue(completeResult);
      mockRefresh.mockReset().mockReturnValue(completeResult);
      mockLogout.mockReset();
    });

    it('rejects when issuer is not a string and serviceConfiguration is not passed', async () => {
      await expect(
        logout(
          unchecked({ ...config, issuer: () => ({}) }),
          { idToken: 'token', postLogoutRedirectUrl: 'redirect' }
        )
      ).rejects.toThrow('Config error: you must provide either an issuer or an end session endpoint');
    });

    it('rejects an empty endSessionEndpoint without an issuer', async () => {
      await expect(
        logout(
          unchecked({ ...config, issuer: undefined, serviceConfiguration: { endSessionEndpoint: '' } }),
          { idToken: 'token', postLogoutRedirectUrl: 'redirect' }
        )
      ).rejects.toMatchObject({
        code: 'configuration_error',
        message: 'Config error: you must provide either an issuer or an end session endpoint',
      });
      expect(mockLogout).not.toHaveBeenCalled();
    });

    it('rejects when serviceConfiguration does not have endSessionEndpoint and issuer is not passed', async () => {
      await expect(
        logout(
          unchecked({ ...config, issuer: undefined }),
          { idToken: 'token', postLogoutRedirectUrl: 'redirect' }
        )
      ).rejects.toThrow('Config error: you must provide either an issuer or an end session endpoint');
    });

    it('rejects when postLogoutRedirectUrl is not a string', async () => {
      await expect(
        logout(config, unchecked({ idToken: 'token', postLogoutRedirectUrl: {} }))
      ).rejects.toThrow('Config error: redirectUrl must be a string');
    });

    it('rejects when idToken is not passed in', async () => {
      await expect(
        logout({ ...config }, unchecked({ postLogoutRedirectUrl: 'redirect' }))
      ).rejects.toThrow('Please pass in the ID token');
    });

    describe('iOS-specific', () => {
      beforeEach(() => {
        require('react-native').Platform.OS = 'ios';
      });

      it('calls the native wrapper with the correct args', () => {
        logout({ ...config }, { idToken: '_token_', postLogoutRedirectUrl: '_redirect_' });
        expect(mockLogout).toHaveBeenCalledWith(logoutRequest());
      });
    });

    describe('Android-specific', () => {
      beforeEach(() => {
        require('react-native').Platform.OS = 'android';
      });

      it('calls the native wrapper with the correct args and undefined dangerouslyAllowInsecureHttpRequests', () => {
        logout({ ...config }, { idToken: '_token_', postLogoutRedirectUrl: '_redirect_' });
        expect(mockLogout).toHaveBeenCalledWith(logoutRequest({ dangerouslyAllowInsecureHttpRequests: false }));
      });

      it('calls the native wrapper with the correct args and dangerouslyAllowInsecureHttpRequests set to `true`', () => {
        logout(
          { ...config, dangerouslyAllowInsecureHttpRequests: true },
          { idToken: '_token_', postLogoutRedirectUrl: '_redirect_' }
        );
        expect(mockLogout).toHaveBeenCalledWith(logoutRequest({ dangerouslyAllowInsecureHttpRequests: true }));
      });

      it('calls the native wrapper with the correct args and dangerouslyAllowInsecureHttpRequests set to `false`', () => {
        logout(
          { ...config, dangerouslyAllowInsecureHttpRequests: false },
          { idToken: '_token_', postLogoutRedirectUrl: '_redirect_' }
        );
        expect(mockLogout).toHaveBeenCalledWith(logoutRequest({ dangerouslyAllowInsecureHttpRequests: false }));
      });
    });
  });

  describe('cancel', () => {
    let mockCancel: jest.Mock;

    beforeEach(() => {
      mockCancel = require('react-native').TurboModuleRegistry.get('RNAppAuth').cancel;
      mockCancel.mockReset();
    });

    it.each(['ios', 'android'])('calls the native cancel without arguments on %s', async platform => {
      require('react-native').Platform.OS = platform;
      mockCancel.mockResolvedValue(true);

      await expect(cancel()).resolves.toBe(true);
      expect(mockCancel.mock.calls).toStrictEqual([[]]);
    });

    it('resolves false when the native module had nothing to cancel', async () => {
      mockCancel.mockResolvedValue(false);
      await expect(cancel()).resolves.toBe(false);
    });

    it('lifts the native error of a rejection, as the other calls do', async () => {
      const failure = Object.assign(new Error('Fixture failure'), {
        code: 'run_time_exception',
        userInfo: { nativeError: 'fixture native error' },
      });
      mockCancel.mockRejectedValue(failure);

      await expect(cancel()).rejects.toMatchObject({
        code: 'run_time_exception',
        nativeError: 'fixture native error',
      });
    });
  });
});
