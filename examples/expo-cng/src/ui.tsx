// The UI primitives of the example apps. examples/demo and examples/expo-cng each keep an identical
// copy of this file and theme.ts on purpose: expo-cng is not a workspace and cannot import from demo.
import React from 'react';
import {
  ActivityIndicator,
  Pressable,
  ScrollView,
  StyleSheet,
  Text,
  View,
} from 'react-native';
import {radius, space, type, useColors} from './theme';

// `insets` come from useSafeAreaInsets() in react-native-safe-area-context.
export function Screen({
  children,
  insets,
}: {
  children: React.ReactNode;
  insets: {top: number; bottom: number; left: number; right: number};
}) {
  const colors = useColors();
  return (
    <ScrollView
      style={{backgroundColor: colors.background}}
      contentContainerStyle={[
        styles.screen,
        {
          paddingTop: insets.top + space.lg,
          paddingBottom: insets.bottom + space.xxl,
          paddingLeft: insets.left + space.lg,
          paddingRight: insets.right + space.lg,
        },
      ]}
      contentInsetAdjustmentBehavior="never">
      {children}
    </ScrollView>
  );
}

export function Header({
  title,
  status,
  signedIn,
}: {
  title: string;
  status: string;
  signedIn: boolean;
}) {
  const colors = useColors();
  return (
    <View style={styles.header}>
      <Text style={[type.title, {color: colors.text}]}>{title}</Text>
      <View style={styles.status}>
        <View
          style={[
            styles.dot,
            {backgroundColor: signedIn ? colors.success : colors.border},
          ]}
        />
        <Text style={[type.body, {color: colors.textMuted}]}>{status}</Text>
      </View>
    </View>
  );
}

export function Section({
  title,
  children,
}: {
  title: string;
  children: React.ReactNode;
}) {
  const colors = useColors();
  const rows = React.Children.toArray(children);
  return (
    <View style={styles.section}>
      <Text
        style={[type.label, styles.sectionTitle, {color: colors.textMuted}]}>
        {title}
      </Text>
      <View
        style={[
          styles.card,
          {backgroundColor: colors.surface, borderColor: colors.border},
        ]}>
        {rows.map((row, index) => (
          <View
            key={index}
            style={[
              styles.row,
              index > 0 && {borderTopColor: colors.border, ...styles.divider},
            ]}>
            {row}
          </View>
        ))}
      </View>
    </View>
  );
}

// A token or a config value on one line, cut in the middle when it does not fit.
export function KeyValue({
  label,
  value,
  mono,
}: {
  label: string;
  value: string;
  mono?: boolean;
}) {
  const colors = useColors();
  return (
    <View>
      <Text style={[type.label, {color: colors.textMuted}]}>{label}</Text>
      <Text
        numberOfLines={1}
        ellipsizeMode="middle"
        style={[mono ? type.mono : type.body, {color: colors.text}]}>
        {value}
      </Text>
    </View>
  );
}

export function Choice<T extends string>({
  options,
  value,
  onChange,
  disabled,
}: {
  options: {value: T; label: string}[];
  value: T;
  onChange: (value: T) => void;
  disabled?: boolean;
}) {
  const colors = useColors();
  return (
    <View
      style={[
        styles.choice,
        {backgroundColor: colors.background},
        disabled && styles.disabled,
      ]}>
      {options.map(option => {
        const selected = option.value === value;
        return (
          <Pressable
            key={option.value}
            accessibilityRole="button"
            accessibilityState={{selected, disabled}}
            disabled={disabled}
            onPress={() => onChange(option.value)}
            style={[
              styles.choiceOption,
              selected && {
                backgroundColor: colors.surface,
                borderColor: colors.border,
              },
            ]}>
            <Text
              style={[
                type.label,
                {color: selected ? colors.text : colors.textMuted},
              ]}>
              {option.label}
            </Text>
          </Pressable>
        );
      })}
    </View>
  );
}

export function Button({
  title,
  onPress,
  variant = 'primary',
  disabled,
  busy,
}: {
  title: string;
  onPress: () => void;
  variant?: 'primary' | 'secondary' | 'danger';
  disabled?: boolean;
  busy?: boolean;
}) {
  const colors = useColors();
  const primary = variant === 'primary';
  const foreground = primary
    ? colors.onAccent
    : variant === 'danger'
    ? colors.danger
    : colors.accent;
  return (
    <Pressable
      accessibilityRole="button"
      accessibilityState={{disabled: disabled || busy}}
      disabled={disabled || busy}
      onPress={onPress}
      style={({pressed}) => [
        styles.button,
        primary
          ? {backgroundColor: colors.accent, borderColor: colors.accent}
          : {backgroundColor: colors.surface, borderColor: colors.border},
        {opacity: disabled && !busy ? 0.4 : pressed ? 0.7 : 1},
      ]}>
      {busy ? (
        <ActivityIndicator color={foreground} />
      ) : (
        <Text style={[type.body, styles.buttonText, {color: foreground}]}>
          {title}
        </Text>
      )}
    </Pressable>
  );
}

const styles = StyleSheet.create({
  screen: {gap: space.xl},
  header: {gap: space.xs, paddingTop: space.sm},
  status: {flexDirection: 'row', alignItems: 'center', gap: space.sm},
  dot: {width: 8, height: 8, borderRadius: 4},
  section: {gap: space.sm},
  sectionTitle: {
    textTransform: 'uppercase',
    letterSpacing: 0.6,
    paddingHorizontal: space.xs,
  },
  card: {
    borderRadius: radius.md,
    borderWidth: StyleSheet.hairlineWidth,
    overflow: 'hidden',
  },
  row: {paddingHorizontal: space.lg, paddingVertical: space.md},
  divider: {borderTopWidth: StyleSheet.hairlineWidth},
  disabled: {opacity: 0.5},
  choice: {flexDirection: 'row', borderRadius: radius.sm, padding: 2},
  choiceOption: {
    flex: 1,
    alignItems: 'center',
    paddingVertical: space.sm,
    borderRadius: radius.sm - 2,
    borderWidth: StyleSheet.hairlineWidth,
    borderColor: 'transparent',
  },
  button: {
    flex: 1,
    minHeight: 48,
    alignItems: 'center',
    justifyContent: 'center',
    paddingHorizontal: space.lg,
    borderRadius: radius.sm,
    borderWidth: StyleSheet.hairlineWidth,
  },
  buttonText: {fontWeight: '600'},
});
