# Google

Full support out of the box.

```js
const GOOGLE_OAUTH_APP_GUID = 'YOUR_GOOGLE_OAUTH_APP_GUID'; // it looks something like 12345678912-k50abcdefghijkabcdefghijkabcdefv
const config = {
  issuer: 'https://accounts.google.com',
  clientId: `${GOOGLE_OAUTH_APP_GUID}.apps.googleusercontent.com`,
  redirectUrl: `com.googleusercontent.apps.${GOOGLE_OAUTH_APP_GUID}:/oauth2redirect/google`,
  scopes: ['openid', 'profile'],
};

// Log in to get an authentication token
const authState = await authorize(config);

// Refresh token, when the provider issued one
if (authState.refreshToken) {
  const refreshedState = await refresh(config, {
    refreshToken: authState.refreshToken,
  });

  // Revoke token, the new one or the one you sent
  await revoke(config, {
    tokenToRevoke: refreshedState.refreshToken ?? authState.refreshToken,
  });
}
```

### Android

Register the redirect scheme in `android/app/build.gradle` (see [Android setup](../usage/manual-setup#android-setup)). With Expo, put the redirect URL in the plugin's `redirectUrls` instead.

```groovy
android {
  defaultConfig {
    manifestPlaceholders = [
      appAuthRedirectScheme: 'com.googleusercontent.apps.YOUR_GOOGLE_OAUTH_APP_GUID'
      // for example com.googleusercontent.apps.12345678912-k50abcdefghijkabcdefghijkabcdefv
    ]
  }
}
```

In the Google Cloud console, turn on the custom URI scheme under **APIs & Services** > **Credentials** > **OAuth 2.0 Client IDs** > your client > **Advanced Settings**. The change can take from 5 minutes to a few hours to apply.
