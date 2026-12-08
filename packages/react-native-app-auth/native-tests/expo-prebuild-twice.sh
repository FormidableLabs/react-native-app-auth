#!/usr/bin/env bash
# Runs the Expo prebuild twice in an Expo app and fails when the second run changes the native
# projects: the config plugin must give the same output when it runs on its own output.
# Usage: bash native-tests/expo-prebuild-twice.sh [app-dir]   (default: examples/expo-cng)
# Needs `yarn build` at the repository root first, and `yarn install --immutable` in the app.
# Deletes and regenerates the app's ios/ and android/ folders (Pods and Gradle output included).
set -euo pipefail

package_dir="$(cd "$(dirname "$0")/.." && pwd)"
repo_dir="$(cd "$package_dir/../.." && pwd)"
app_dir="$(cd "${1:-$repo_dir/examples/expo-cng}" && pwd)"

fail() {
  echo "expo-prebuild-twice: $*" >&2
  exit 1
}

# A stale plugin/build would test old plugin code.
while IFS= read -r source; do
  relative="${source#"$package_dir/plugin/src/"}"
  built="$package_dir/plugin/build/${relative%.ts}.js"
  if [ ! -f "$built" ] || [ "$source" -nt "$built" ]; then
    fail "plugin/build is missing or older than plugin/src/$relative. Run yarn build at the repository root."
  fi
done < <(find "$package_dir/plugin/src" -name '*.ts' -not -path '*/__tests__/*')

[ -x "$app_dir/node_modules/.bin/expo" ] || fail "no expo in $app_dir/node_modules. Run yarn install --immutable there."

snapshot="$(mktemp -d)"
trap 'rm -rf "$snapshot"' EXIT

cd "$app_dir"
echo "expo-prebuild-twice: first run (--clean) in $app_dir"
CI=1 ./node_modules/.bin/expo prebuild --clean --no-install
cp -R ios android "$snapshot/"

# Since SDK 58 prebuild recreates the folders by default; --no-clean applies the plugins to them.
echo "expo-prebuild-twice: second run (--no-clean) on the first run's output"
CI=1 ./node_modules/.bin/expo prebuild --no-clean --no-install

status=0
for platform in ios android; do
  if ! diff -r "$snapshot/$platform" "$platform"; then
    echo "expo-prebuild-twice: the second prebuild changed $platform/" >&2
    status=1
  fi
done
[ "$status" -eq 0 ] && echo "expo-prebuild-twice: identical output (ios/, android/)"
exit "$status"
