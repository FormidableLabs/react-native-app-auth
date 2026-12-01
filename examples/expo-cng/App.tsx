import { useEffect, useState } from 'react';
import { Alert, StyleSheet, View } from 'react-native';
import { StatusBar } from 'expo-status-bar';
import {
  AuthConfiguration,
  AuthorizeTokenResult,
  authorize,
  logout,
  prefetchConfiguration,
  refresh,
  resumePendingAuthorize,
  revoke,
} from 'react-native-app-auth';
import {
  SafeAreaProvider,
  initialWindowMetrics,
  useSafeAreaInsets,
} from 'react-native-safe-area-context';
import { space } from './src/theme';
import { Button, Header, KeyValue, Screen, Section } from './src/ui';

const config = {
  issuer: 'https://demo.duendesoftware.com',
  clientId: 'interactive.public',
  redirectUrl: 'io.identityserver.demo:/oauthredirect',
  scopes: ['openid', 'profile', 'email', 'offline_access'],
} satisfies AuthConfiguration;

// Android only: a sign-in whose result arrived after the app was killed or reloaded. Claimed once
// per launch, so development Strict Mode's second effect run shares the same claim.
let startupClaim: Promise<AuthorizeTokenResult | null> | undefined;

export default function App() {
  return (
    <SafeAreaProvider initialMetrics={initialWindowMetrics}>
      <Demo />
    </SafeAreaProvider>
  );
}

function Demo() {
  const insets = useSafeAreaInsets();
  const [session, setSession] = useState<AuthorizeTokenResult | null>(null);
  const [busy, setBusy] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const refreshToken = session?.refreshToken;
  const idToken = session?.idToken;

  useEffect(() => {
    let mounted = true;
    startupClaim ??= resumePendingAuthorize({ connectionTimeoutSeconds: 5 });
    startupClaim
      .then(result => {
        if (mounted && result) {
          setSession(result);
          setNotice('Signed in (resumed).');
        }
      })
      .catch(error => mounted && Alert.alert('Resume failed', (error as Error).message));
    return () => {
      mounted = false;
    };
  }, []);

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

  // Not a busy action: on Android the result arrives once discovery settles, and the other
  // buttons stay usable meanwhile.
  const prefetch = () =>
    prefetchConfiguration({ ...config, warmAndPrefetchChrome: true, connectionTimeoutSeconds: 5 })
      .then(result => setNotice(`Prefetch returned ${result}.`))
      .catch(error => Alert.alert('Prefetch failed', (error as Error).message));

  const signIn = () =>
    run('Sign in', async () => {
      setSession(
        await authorize({
          ...config,
          connectionTimeoutSeconds: 5,
          iosPrefersEphemeralSession: true,
        })
      );
      return 'Signed in.';
    });

  const refreshTokens = (token: string) =>
    run('Refresh', async () => {
      const result = await refresh(config, { refreshToken: token });
      // A refresh result has no scopes, and the provider may not issue a new refresh token.
      setSession(
        current => current && { ...current, ...result, refreshToken: result.refreshToken ?? token }
      );
      return 'Tokens refreshed.';
    });

  const revokeToken = (accessToken: string) =>
    run('Revoke', async () => {
      await revoke(config, { tokenToRevoke: accessToken, sendClientId: true });
      setSession(null);
      return 'Access token revoked.';
    });

  const signOut = (token: string) =>
    run('Log out', async () => {
      await logout(config, { idToken: token, postLogoutRedirectUrl: config.redirectUrl });
      setSession(null);
      return 'Signed out at the provider.';
    });

  return (
    <Screen insets={insets}>
      <StatusBar style="auto" />
      <Header
        title="App Auth Expo demo"
        signedIn={session != null}
        status={notice ?? (session ? 'Signed in.' : 'Signed out.')}
      />

      <Section title="Provider">
        <KeyValue label="Issuer" value={config.issuer} />
        <KeyValue label="Client ID" value={config.clientId} />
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
          <>
            <Button
              title="Sign in"
              busy={busy === 'Sign in'}
              disabled={busy != null}
              onPress={signIn}
            />
            <Button title="Prefetch" variant="secondary" onPress={prefetch} />
          </>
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
  actions: { flexDirection: 'row', gap: space.sm },
});
