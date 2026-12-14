import type { ConfigPlugin } from '@expo/config-plugins';

export interface AppAuthProps {
  redirectUrls?: string[];
  ios?: {
    urlScheme?: string;
  };
  android?: {
    appAuthRedirectScheme?: string;
  };
}

export type AppAuthConfigPlugin = ConfigPlugin<AppAuthProps | undefined>;
/** The schemes each platform registers, as `resolveOptions` returns them. */
export interface PlatformProps {
  ios: {
    urlSchemes: string[];
  };
  android: {
    /** The `appAuthRedirectScheme` manifest placeholder. */
    appAuthRedirectScheme: string;
    /** The later schemes, added to the redirect activity in the app's manifest. */
    extraRedirectSchemes: string[];
  };
}
