import type { ConfigPlugin, InfoPlist } from '@expo/config-plugins';
import { configPlugins } from '../config-plugins';
import { PlatformProps } from '../types';

const { withInfoPlist } = configPlugins;

export const addUrlScheme = (
  infoPlist: InfoPlist,
  urlScheme?: string
): InfoPlist => {
  if (!urlScheme) {
    return infoPlist;
  }

  if (!infoPlist.CFBundleURLTypes) {
    infoPlist.CFBundleURLTypes = [];
  }

  const hasScheme = infoPlist.CFBundleURLTypes.some(urlType =>
    urlType.CFBundleURLSchemes?.includes(urlScheme)
  );

  if (!hasScheme) {
    infoPlist.CFBundleURLTypes.push({
      CFBundleURLName: '$(PRODUCT_BUNDLE_IDENTIFIER)',
      CFBundleURLSchemes: [urlScheme],
    });
  }

  return infoPlist;
};

export const withUrlSchemes: ConfigPlugin<PlatformProps> = (config, props) => {
  return withInfoPlist(config, cfg => {
    for (const urlScheme of props.ios.urlSchemes) {
      cfg.modResults = addUrlScheme(cfg.modResults, urlScheme);
    }

    return cfg;
  });
};
