// The design tokens of the example apps. examples/demo and examples/expo-cng each keep an identical
// copy of this file and ui.tsx on purpose: expo-cng is not a workspace and cannot import from demo.
import {Platform, useColorScheme} from 'react-native';

// Every text colour meets WCAG AA (4.5:1) on both `background` and `surface`.
const palettes = {
  light: {
    background: '#F4F5F7',
    surface: '#FFFFFF',
    border: '#E2E5EA',
    text: '#15181E',
    textMuted: '#596273',
    accent: '#2F55C8',
    onAccent: '#FFFFFF',
    success: '#17794A',
    danger: '#B8322A',
  },
  dark: {
    background: '#0E1014',
    surface: '#171A20',
    border: '#2A2F38',
    text: '#ECEEF2',
    textMuted: '#9BA3B2',
    accent: '#8AA6F6',
    onAccent: '#0E1014',
    success: '#5CC892',
    danger: '#F08A80',
  },
};

export type Colors = typeof palettes.light;

export const space = {xs: 4, sm: 8, md: 12, lg: 16, xl: 24, xxl: 32};

export const radius = {sm: 8, md: 12};

export const type = {
  title: {fontSize: 24, lineHeight: 30, fontWeight: '700'},
  body: {fontSize: 16, lineHeight: 22},
  label: {fontSize: 13, lineHeight: 18, fontWeight: '600'},
  mono: {
    fontSize: 13,
    lineHeight: 18,
    fontFamily: Platform.select({ios: 'Menlo', default: 'monospace'}),
  },
} as const;

export function useColors(): Colors {
  return palettes[useColorScheme() === 'dark' ? 'dark' : 'light'];
}
