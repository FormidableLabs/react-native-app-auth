import {useEffect, useState} from 'react';
import {Alert, StatusBar, StyleSheet, View, useColorScheme} from 'react-native';
import {
  AuthConfiguration,
  AuthorizeTokenResult,
  authorize,
  logout,
  prefetchConfiguration,
  refresh,
  revoke,
} from 'react-native-app-auth';
import {
  SafeAreaProvider,
  initialWindowMetrics,
  useSafeAreaInsets,
} from 'react-native-safe-area-context';
import {space} from './src/theme';
import {Button, Choice, Header, KeyValue, Screen, Section} from './src/ui';

const providers = {
  duende: {
    label: 'Duende',
    config: {
      issuer: 'https://demo.duendesoftware.com',
      clientId: 'interactive.public',
      redirectUrl: 'io.identityserver.demo:/oauthredirect',
      scopes: ['openid', 'profile', 'email', 'offline_access'],
    },
  },
  auth0: {
    label: 'Auth0',
    config: {
      issuer: 'https://rnaa-demo.eu.auth0.com',
      clientId: 'VtXdAoGFcYzZ3IJaNy4UIS5RNHhdbKbU',
      redirectUrl: 'rnaa-demo://oauthredirect',
      scopes: ['openid', 'profile', 'email', 'offline_access'],
    },
  },
} satisfies Record<string, {label: string; config: AuthConfiguration}>;

type Provider = keyof typeof providers;

const providerOptions = (Object.keys(providers) as Provider[]).map(value => ({
  value,
  label: providers[value].label,
}));

export default function App() {
  return (
    <SafeAreaProvider initialMetrics={initialWindowMetrics}>
      <Demo />
    </SafeAreaProvider>
  );
}

function Demo() {
  const insets = useSafeAreaInsets();
  const isDark = useColorScheme() === 'dark';
  const [provider, setProvider] = useState<Provider>('duende');
  const [session, setSession] = useState<AuthorizeTokenResult | null>(null);
  const [busy, setBusy] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const {config} = providers[provider];
  const refreshToken = session?.refreshToken;
  const idToken = session?.idToken;

  // Fetch the discovery document ahead of time; on Android this also warms up Chrome. If it fails,
  // sign-in fetches the document itself.
  useEffect(() => {
    prefetchConfiguration({
      ...config,
      warmAndPrefetchChrome: true,
      connectionTimeoutSeconds: 5,
    }).catch(() => {});
  }, [config]);

  async function run(label: string, action: () => Promise<string>) {
    setBusy(label);
    try {
      setNotice(await action());
    } catch (error) {
      Alert.alert(`${label} failed`, (error as Error).message);
    } finally {
      setBusy(null);
    }
  }

  const signIn = () =>
    run('Sign in', async () => {
      setSession(
        await authorize({
          ...config,
          connectionTimeoutSeconds: 5,
          iosPrefersEphemeralSession: true,
        }),
      );
      return 'Signed in.';
    });

  const refreshTokens = (token: string) =>
    run('Refresh', async () => {
      const result = await refresh(config, {refreshToken: token});
      // A refresh result has no scopes, and the provider may not issue a new refresh token.
      setSession(
        current =>
          current && {
            ...current,
            ...result,
            refreshToken: result.refreshToken ?? token,
          },
      );
      return 'Tokens refreshed.';
    });

  const revokeToken = (accessToken: string) =>
    run('Revoke', async () => {
      await revoke(config, {tokenToRevoke: accessToken, sendClientId: true});
      setSession(null);
      return 'Access token revoked.';
    });

  const signOut = (token: string) =>
    run('Log out', async () => {
      await logout(config, {
        idToken: token,
        postLogoutRedirectUrl: config.redirectUrl,
      });
      setSession(null);
      return 'Signed out at the provider.';
    });

  return (
    <Screen insets={insets}>
      <StatusBar barStyle={isDark ? 'light-content' : 'dark-content'} />
      <Header
        title="App Auth demo"
        signedIn={session != null}
        status={notice ?? (session ? 'Signed in.' : 'Signed out.')}
      />

      <Section title="Provider">
        <Choice
          options={providerOptions}
          value={provider}
          onChange={value => {
            setProvider(value);
            setNotice(null);
          }}
          disabled={session != null || busy != null}
        />
        <KeyValue label="Issuer" value={config.issuer} />
        <KeyValue label="Redirect URL" value={config.redirectUrl} />
      </Section>

      <View style={styles.actions}>
        {session ? (
          <>
            {refreshToken ? (
              <Button
                title="Refresh"
                variant="secondary"
                busy={busy === 'Refresh'}
                disabled={busy != null}
                onPress={() => refreshTokens(refreshToken)}
              />
            ) : null}
            {idToken ? (
              <Button
                title="Log out"
                variant="secondary"
                busy={busy === 'Log out'}
                disabled={busy != null}
                onPress={() => signOut(idToken)}
              />
            ) : null}
            <Button
              title="Revoke"
              variant="danger"
              busy={busy === 'Revoke'}
              disabled={busy != null}
              onPress={() => revokeToken(session.accessToken)}
            />
          </>
        ) : (
          <Button
            title={`Sign in with ${providers[provider].label}`}
            busy={busy === 'Sign in'}
            disabled={busy != null}
            onPress={signIn}
          />
        )}
      </View>

      {session ? (
        <Section title="Session">
          <KeyValue label="Access token" value={session.accessToken} mono />
          <KeyValue
            label="Expires"
            value={
              session.accessTokenExpirationDate
                ? new Date(session.accessTokenExpirationDate).toLocaleString()
                : 'Not given'
            }
          />
          <KeyValue label="Refresh token" value={refreshToken ?? 'None'} mono />
          <KeyValue label="ID token" value={idToken ?? 'None'} mono />
          <KeyValue label="Scopes" value={session.scopes.join(' ') || 'None'} />
        </Section>
      ) : null}
    </Screen>
  );
}

const styles = StyleSheet.create({
  actions: {flexDirection: 'row', gap: space.sm},
});
