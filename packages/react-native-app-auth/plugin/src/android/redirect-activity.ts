import type { AndroidConfig as AndroidConfigTypes, ConfigPlugin } from '@expo/config-plugins';
import { configPlugins } from '../config-plugins';
import { PlatformProps } from '../types';

const { AndroidConfig, WarningAggregator, withAndroidManifest } = configPlugins;

type AndroidManifest = AndroidConfigTypes.Manifest.AndroidManifest;
type ManifestActivity = AndroidConfigTypes.Manifest.ManifestActivity;

const REDIRECT_ACTIVITY = 'com.rnappauth.RNAppAuthRedirectActivity';
const VIEW = 'android.intent.action.VIEW';
const CATEGORIES = ['android.intent.category.DEFAULT', 'android.intent.category.BROWSABLE'];

const redirectActivity = (schemes: string[]): ManifestActivity => ({
  $: { 'android:name': REDIRECT_ACTIVITY, 'android:exported': 'true' },
  'intent-filter': [
    {
      action: [{ $: { 'android:name': VIEW } }],
      category: CATEGORIES.map(name => ({ $: { 'android:name': name } })),
      data: schemes.map(scheme => ({ $: { 'android:scheme': scheme } })),
    },
  ],
});

// The entry this plugin writes: the activity's name and exported flag, and one filter of schemes.
const isPluginEntry = (activity: ManifestActivity): boolean => {
  const schemes = (activity['intent-filter']?.[0]?.data ?? []).map(data => data.$['android:scheme'] ?? '');
  return JSON.stringify(activity) === JSON.stringify(redirectActivity(schemes));
};

// The library's manifest receives the placeholder's scheme. The later schemes go into the app's
// manifest as a second intent filter of the same activity, which the manifest merger combines with
// the library's.
export const setRedirectActivitySchemes = (manifest: AndroidManifest, schemes: string[]): AndroidManifest => {
  const application = AndroidConfig.Manifest.getMainApplicationOrThrow(manifest);
  const activities = application.activity ?? [];
  const index = activities.findIndex(activity => activity.$['android:name'] === REDIRECT_ACTIVITY);
  if (index >= 0 && !isPluginEntry(activities[index])) {
    if (schemes.length > 0) {
      WarningAggregator.addWarningAndroid(
        'react-native-app-auth',
        `AndroidManifest.xml declares ${REDIRECT_ACTIVITY} itself, so the plugin does not add the redirect schemes ${schemes.join(', ')}. Add them to that declaration.`
      );
    }
    return manifest;
  }
  if (schemes.length === 0) {
    if (index >= 0) {
      application.activity = activities.filter((_, i) => i !== index);
    }
    return manifest;
  }
  application.activity = index >= 0
    ? activities.map((activity, i) => (i === index ? redirectActivity(schemes) : activity))
    : [...activities, redirectActivity(schemes)];
  return manifest;
};

export const withRedirectActivitySchemes: ConfigPlugin<PlatformProps> = (config, props) =>
  withAndroidManifest(config, cfg => {
    cfg.modResults = setRedirectActivitySchemes(cfg.modResults, props.android.extraRedirectSchemes);
    return cfg;
  });
