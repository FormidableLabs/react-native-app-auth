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

class UnreadableSwift extends Error {
  constructor(readonly what: string) {
    super(what);
  }
}

// Reads the comment or string literal that starts at `i` as Swift's lexer does, and returns the index
// of its last character, or null when neither starts there. `//` runs to the end of the line, and
// `/* */` comments nest. Only single-line strings are read: a form the scan does not model (a
// multi-line or raw string, a string inside an interpolation) or an unterminated string throws.
const readCommentOrString = (contents: string, i: number): { comment: boolean; end: number } | null => {
  if (contents.startsWith('//', i)) {
    const lineEnd = contents.indexOf('\n', i);
    return { comment: true, end: (lineEnd === -1 ? contents.length : lineEnd) - 1 };
  }
  if (contents.startsWith('/*', i)) {
    let depth = 0;
    for (let j = i; j < contents.length; j++) {
      if (contents.startsWith('/*', j)) {
        depth++;
        j++;
      } else if (contents.startsWith('*/', j)) {
        depth--;
        j++;
        if (depth === 0) {
          return { comment: true, end: j };
        }
      }
    }
    return { comment: true, end: contents.length - 1 };
  }
  if (contents[i] === '#' && /^#+"/.test(contents.slice(i))) {
    throw new UnreadableSwift('a raw string literal');
  }
  if (contents[i] !== '"') {
    return null;
  }
  if (contents.startsWith('"""', i)) {
    throw new UnreadableSwift('a multi-line string literal');
  }
  i++;
  while (contents[i] !== '"') {
    if (i >= contents.length || contents[i] === '\n') {
      throw new UnreadableSwift('an unterminated string literal');
    }
    if (contents[i] === '\\' && contents[i + 1] === '(') {
      // Interpolation: skip to its closing parenthesis; a string inside it is not read.
      let parens = 0;
      for (i++; i < contents.length; i++) {
        if (contents[i] === '"') {
          throw new UnreadableSwift('a string inside an interpolation');
        }
        if (contents[i] === '\n') {
          throw new UnreadableSwift('an unterminated string literal');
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
  return { comment: false, end: i };
};

// The contents with each comment character replaced by a space (line breaks kept), so offsets stay
// valid and a method that is only commented out is not found. The scan stops at a string it cannot
// read: from `unreadFrom` on, the text is left as it is, and `unreadable` names the string.
const withoutComments = (contents: string): { code: string; unreadFrom: number; unreadable?: string } => {
  let code = '';
  for (let i = 0; i < contents.length; i++) {
    let token: ReturnType<typeof readCommentOrString>;
    try {
      token = readCommentOrString(contents, i);
    } catch (error) {
      if (!(error instanceof UnreadableSwift)) {
        throw error;
      }
      return { code: code + contents.slice(i), unreadFrom: i, unreadable: error.what };
    }
    if (!token) {
      code += contents[i];
      continue;
    }
    const text = contents.slice(i, token.end + 1);
    code += token.comment ? text.replace(/[^\n]/g, ' ') : text;
    i = token.end;
  }
  return { code, unreadFrom: contents.length };
};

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
    let token: ReturnType<typeof readCommentOrString>;
    try {
      token = readCommentOrString(contents, i);
    } catch (error) {
      throw error instanceof UnreadableSwift ? unreadable(error.what) : error;
    }
    if (token) {
      i = token.end;
    } else if (contents[i] === '{') {
      depth++;
    } else if (contents[i] === '}') {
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
// class has none. A method that only the loose pattern finds is left to the developer. Overrides are
// looked for with comments taken out, so one that is only commented out counts as absent.
const patchOrAddMethod = (
  contents: string,
  method: { name: string; pattern: RegExp; loosePattern: RegExp; override: string; parameter: string },
  block: (parameter: string) => string,
  marker: (parameter: string) => string
): string => {
  const { code, unreadFrom, unreadable } = withoutComments(contents);
  // Past a string the scan cannot read, a match may be live code or a comment, so do not guess.
  const readable = (index: number, length: number): number => {
    if (index !== -1 && index + length > unreadFrom) {
      throw new AppDelegatePatchError(
        `could not tell whether ${method.name} is commented out (AppDelegate.swift holds ${unreadable})`,
        [method.name]
      );
    }
    return index;
  };

  const existing = method.pattern.exec(code);
  if (existing) {
    readable(existing.index, existing[0].length);
  }
  const parameter = existing?.[1] ?? method.parameter;
  if (readable(code.indexOf(marker(parameter)), marker(parameter).length) !== -1) {
    return contents;
  }
  if (existing) {
    const end = existing.index + existing[0].length;
    return `${contents.slice(0, end)}\n    ${block(parameter)}\n${contents.slice(end)}`;
  }
  const loose = method.loosePattern.exec(code);
  if (loose) {
    readable(loose.index, loose[0].length);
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

  // A property that is only commented out counts as absent, as the overrides do.
  if (!APP_AUTH_DELEGATE_PROPERTY_PATTERN.test(withoutComments(contents).code)) {
    const reactNativeFactoryPattern =
      /^(\s*)(?:(?:public|internal|fileprivate|private)\s+)?var\s+reactNativeFactory\s*:\s*RCTReactNativeFactory\?\s*$/m;
    const factoryMatch = contents.match(reactNativeFactoryPattern);
    if (factoryMatch) {
      const indent = factoryMatch[1];
      contents = contents.replace(
        reactNativeFactoryPattern,
        match => `${match}\n\n${indent}${APP_AUTH_DELEGATE_PROPERTY}`
      );
    } else if (APP_DELEGATE_CLASS_PATTERN.test(contents)) {
      // The overrides below read the property, so going on without it would only fail in Xcode.
      throw new AppDelegatePatchError(
        'could not find `var reactNativeFactory` to add the authorizationFlowManagerDelegate property after',
        [OPEN_URL_METHOD, USER_ACTIVITY_METHOD]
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
    url => `resumeExternalUserAgentFlow(with: ${url})`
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
    () => 'resumeExternalUserAgentFlow(with: webpageURL)'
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
