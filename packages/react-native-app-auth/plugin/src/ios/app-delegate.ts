import type { ConfigPlugin } from '@expo/config-plugins';
import { configPlugins, iosCodeMod } from '../config-plugins';
import { assertSupportedExpoSdk, isSupportedExpoSdk } from '../expo-version';

const { withAppDelegate } = configPlugins;

const APP_AUTH_PROTOCOL = 'RNAppAuthAuthorizationFlowManager';
const APP_AUTH_DELEGATE_PROPERTY =
  'public weak var authorizationFlowManagerDelegate: RNAppAuthAuthorizationFlowManagerDelegate?';
const APP_AUTH_DELEGATE_PROPERTY_PATTERN =
  /\bvar\s+authorizationFlowManagerDelegate\s*:\s*RNAppAuthAuthorizationFlowManagerDelegate\??/;
const appAuthUserActivityBlock = (userActivity: string) => `if ${userActivity}.activityType == NSUserActivityTypeBrowsingWeb,
      let webpageURL = ${userActivity}.webpageURL,
      let authorizationFlowManagerDelegate = self.authorizationFlowManagerDelegate,
      authorizationFlowManagerDelegate.resumeExternalUserAgentFlow(with: webpageURL) {
      return true
    }`;
const appAuthResumeBlock = (url: string) => `if let authorizationFlowManagerDelegate = self.authorizationFlowManagerDelegate {
      if authorizationFlowManagerDelegate.resumeExternalUserAgentFlow(with: ${url}) {
        return true
      }
    }`;

const APP_DELEGATE_CLASS_PATTERN = /^(\s*(?:public\s+)?class\s+AppDelegate\s*:\s*ExpoAppDelegate)([^{]*)(\{)/m;
// Any modifiers (@objc, public, open, override) may come before `func`; the patch goes after `{`.
// Group 1 is the internal parameter name.
const OPEN_URL_PATTERN =
  /func\s+application\s*\(\s*_\s+\w+\s*:\s*UIApplication\s*,\s*open\s+(\w+)\s*:\s*URL\b[^{]*\{/m;
const USER_ACTIVITY_PATTERN =
  /func\s+application\s*\(\s*_\s+\w+\s*:\s*UIApplication\s*,\s*continue\s+(\w+)\s*:\s*NSUserActivity\b[^{]*\{/m;
// Looser shapes of the same methods. One that matches only these is never duplicated.
const OPEN_URL_LOOSE_PATTERN = /func\s+application\s*\([^)]*\bopen\s+\w+\s*:\s*(?:\w+\.)?URL\b/m;
const USER_ACTIVITY_LOOSE_PATTERN = /func\s+application\s*\([^)]*\bcontinue\s+\w+\s*:\s*(?:\w+\.)?NSUserActivity\b/m;

const OPEN_URL_METHOD = 'application(_:open:options:)';
const USER_ACTIVITY_METHOD = 'application(_:continue:restorationHandler:)';
const MANUAL_SETUP =
  'https://commerce.nearform.com/open-source/react-native-app-auth/docs/usage/manual-setup#define-openurl-callback-in-appdelegate';

// Expo SDK 58 templates no longer override these; ExpoAppSceneDelegate still routes
// scene URLs and user activities through them, so the plugin adds them when missing.
const OPEN_URL_OVERRIDE = `  public override func application(
    _ app: UIApplication,
    open url: URL,
    options: [UIApplication.OpenURLOptionsKey: Any] = [:]
  ) -> Bool {
    ${appAuthResumeBlock('url')}

    return super.application(app, open: url, options: options)
  }`;
const USER_ACTIVITY_OVERRIDE = `  public override func application(
    _ application: UIApplication,
    continue userActivity: NSUserActivity,
    restorationHandler: @escaping ([UIUserActivityRestoring]?) -> Void
  ) -> Bool {
    ${appAuthUserActivityBlock('userActivity')}

    return super.application(application, continue: userActivity, restorationHandler: restorationHandler)
  }`;

export class AppDelegatePatchError extends Error {
  constructor(problem: string, methods: string[]) {
    super(
      `react-native-app-auth ${problem}. Add the redirect handling to ${methods.join(' and ')} in AppDelegate.swift by hand, as shown in ${MANUAL_SETUP}`
    );
    this.name = 'AppDelegatePatchError';
  }
}

// Index of the brace that closes the AppDelegate class, skipping comments and single-line string
// literals, or -1 when there is no Expo AppDelegate class. Anything the scan cannot read for certain
// (a multi-line or raw string, a string inside an interpolation, no balanced end) throws, so the
// plugin never adds methods in the wrong place.
const findAppDelegateClassEnd = (contents: string): number => {
  const declaration = APP_DELEGATE_CLASS_PATTERN.exec(contents);
  if (!declaration) {
    return -1;
  }

  const unreadable = (what: string) =>
    new AppDelegatePatchError(
      `could not find the end of the AppDelegate class (it holds ${what})`,
      [OPEN_URL_METHOD, USER_ACTIVITY_METHOD]
    );

  let depth = 0;
  for (let i = declaration.index + declaration[0].length - 1; i < contents.length; i++) {
    const char = contents[i];
    if (char === '/' && contents[i + 1] === '/') {
      const lineEnd = contents.indexOf('\n', i);
      i = lineEnd === -1 ? contents.length : lineEnd;
    } else if (char === '/' && contents[i + 1] === '*') {
      const commentEnd = contents.indexOf('*/', i + 2);
      i = commentEnd === -1 ? contents.length : commentEnd + 1;
    } else if (char === '#' && /^#+"/.test(contents.slice(i))) {
      throw unreadable('a raw string literal');
    } else if (char === '"') {
      if (contents.startsWith('"""', i)) {
        throw unreadable('a multi-line string literal');
      }
      i++;
      while (contents[i] !== '"') {
        if (i >= contents.length || contents[i] === '\n') {
          throw unreadable('an unterminated string literal');
        }
        if (contents[i] === '\\' && contents[i + 1] === '(') {
          // Interpolation: skip to its closing parenthesis; a string inside it is not read.
          let parens = 0;
          for (i++; i < contents.length; i++) {
            if (contents[i] === '"') {
              throw unreadable('a string inside an interpolation');
            }
            if (contents[i] === '\n') {
              throw unreadable('an unterminated string literal');
            }
            if (contents[i] === '(') {
              parens++;
            } else if (contents[i] === ')' && --parens === 0) {
              break;
            }
          }
          i++;
        } else {
          i += contents[i] === '\\' ? 2 : 1;
        }
      }
    } else if (char === '{') {
      depth++;
    } else if (char === '}') {
      depth--;
      if (depth === 0) {
        return i;
      }
    }
  }

  throw unreadable('braces that do not balance');
};

const appendToAppDelegateClass = (contents: string, member: string, description: string): string => {
  const classEnd = findAppDelegateClassEnd(contents);
  if (classEnd === -1) {
    throw new Error(
      `react-native-app-auth could not add ${description} because it could not find the Expo AppDelegate class`
    );
  }

  return `${contents.slice(0, classEnd).replace(/\s*$/, '')}\n\n${member}\n${contents.slice(classEnd)}`;
};

// Patches an existing override in place with its own parameter name, or adds the override when the
// class has none. A method that only the loose pattern finds is left to the developer.
const patchOrAddMethod = (
  contents: string,
  method: { name: string; pattern: RegExp; loosePattern: RegExp; override: string; parameter: string },
  block: (parameter: string) => string,
  isPatched: (contents: string, parameter: string) => boolean
): string => {
  const existing = method.pattern.exec(contents);
  const parameter = existing?.[1] ?? method.parameter;
  if (isPatched(contents, parameter)) {
    return contents;
  }
  if (existing) {
    const end = existing.index + existing[0].length;
    return `${contents.slice(0, end)}\n    ${block(parameter)}\n${contents.slice(end)}`;
  }
  if (method.loosePattern.test(contents)) {
    throw new AppDelegatePatchError(`could not patch the existing ${method.name}`, [method.name]);
  }
  return appendToAppDelegateClass(contents, method.override, method.name);
};

export const applyExpoAppDelegatePatch = (contents: string): string => {
  contents = contents.replace(
    APP_DELEGATE_CLASS_PATTERN,
    (match, declaration, conformances, openingBrace) => {
      if (conformances.includes(APP_AUTH_PROTOCOL)) {
        return match;
      }

      const trailingWhitespace = conformances.match(/\s*$/)?.[0] ?? '';
      const existingConformances = conformances.slice(
        0,
        conformances.length - trailingWhitespace.length
      );

      return `${declaration}${existingConformances}, ${APP_AUTH_PROTOCOL}${trailingWhitespace}${openingBrace}`;
    }
  );

  if (!APP_AUTH_DELEGATE_PROPERTY_PATTERN.test(contents)) {
    const reactNativeFactoryPattern =
      /^(\s*)(?:public\s+)?var\s+reactNativeFactory\s*:\s*RCTReactNativeFactory\?\s*$/m;
    const factoryMatch = contents.match(reactNativeFactoryPattern);
    if (factoryMatch) {
      const indent = factoryMatch[1];
      contents = contents.replace(
        reactNativeFactoryPattern,
        match => `${match}\n\n${indent}${APP_AUTH_DELEGATE_PROPERTY}`
      );
    }
  }

  contents = patchOrAddMethod(
    contents,
    {
      name: OPEN_URL_METHOD,
      pattern: OPEN_URL_PATTERN,
      loosePattern: OPEN_URL_LOOSE_PATTERN,
      override: OPEN_URL_OVERRIDE,
      parameter: 'url',
    },
    appAuthResumeBlock,
    (current, url) => current.includes(`resumeExternalUserAgentFlow(with: ${url})`)
  );

  contents = patchOrAddMethod(
    contents,
    {
      name: USER_ACTIVITY_METHOD,
      pattern: USER_ACTIVITY_PATTERN,
      loosePattern: USER_ACTIVITY_LOOSE_PATTERN,
      override: USER_ACTIVITY_OVERRIDE,
      parameter: 'userActivity',
    },
    appAuthUserActivityBlock,
    current => current.includes('resumeExternalUserAgentFlow(with: webpageURL)')
  );

  return contents;
};

const withAppDelegateSwift: ConfigPlugin = rootConfig => {
  return withAppDelegate(rootConfig, config => {
    assertSupportedExpoSdk(config, config.modRequest.projectRoot);
    config.modResults.contents = applyExpoAppDelegatePatch(config.modResults.contents);
    return config;
  });
};

export const withLegacyAppAuthAppDelegate: ConfigPlugin = rootConfig => {
  return withAppDelegate(rootConfig, config => {
    let { contents } = config.modResults;

    // insert the code that handles the custom scheme redirections
    contents = iosCodeMod.insertContentsInsideObjcFunctionBlock(
      contents,
      'application:openURL:options:',
      `// react-native-app-auth
  if ([self.authorizationFlowManagerDelegate resumeExternalUserAgentFlowWithURL:url]) {
    return YES;
  }
`,
      { position: 'head' }
    );

    config.modResults.contents = contents;
    return config;
  });
};

export const withAppAuthAppDelegate: ConfigPlugin = rootConfig => {
  if (isSupportedExpoSdk(rootConfig)) {
    return withAppDelegateSwift(rootConfig);
  }

  return withLegacyAppAuthAppDelegate(rootConfig);
};
