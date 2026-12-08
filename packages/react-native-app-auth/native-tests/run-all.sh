#!/usr/bin/env bash
# Runs the native checks one after another, prints PASS or FAIL for each and a summary, and exits
# non-zero when any check fails. Needs no Metro and no provider credentials.
# Run `bash native-tests/run-all.sh --help` for the checks and flags.
set -uo pipefail

package_dir="$(cd "$(dirname "$0")/.." && pwd)"
repo_dir="$(cd "$package_dir/../.." && pwd)"
demo_dir="$repo_dir/examples/demo"

usage() {
  cat <<'USAGE'
Usage: yarn test:native [flags]

Checks, in order (default: the first five):
  swift            yarn test:swift (iOS Swift core, macOS)
  redirects        yarn test:ios-redirects (iOS redirect router, macOS)
  kotlin           Kotlin JVM tests through examples/demo/android, after deleting android/build/kotlin;
                   --rerun, so every run executes the tests instead of reporting an UP-TO-DATE result
  ios-build        bare demo for the iOS simulator (generic destination, host architecture);
                   runs pod install first when Pods/ is missing or stale
  android-build    bare demo :app:assembleDebug for the host ABI
  expo-prebuild    yarn test:expo-prebuild (opt-in; regenerates examples/expo-cng ios/ and android/)
  ios-presenter    yarn test:ios-presenter <udid> (needs --ios-udid)
  android-recovery yarn test:android-recovery <serial> (needs --android-serial)

Flags:
  --only a,b              run only these checks, in the order above
  --expo-prebuild         add expo-prebuild
  --ios-udid <udid>       add ios-presenter on this booted simulator
  --android-serial <s>    add android-recovery on this booted emulator
  --all-abis              build Android for every ABI in the demo's gradle.properties
  -h, --help              show this help
USAGE
}

all_checks=(swift redirects kotlin ios-build android-build expo-prebuild ios-presenter android-recovery)
only=""
expo_prebuild=0
ios_udid=""
android_serial=""
all_abis=0

while [ $# -gt 0 ]; do
  case "$1" in
    --only) only="${2:?--only needs a list}"; shift 2 ;;
    --only=*) only="${1#--only=}"; shift ;;
    --expo-prebuild) expo_prebuild=1; shift ;;
    --ios-udid) ios_udid="${2:?--ios-udid needs a UDID}"; shift 2 ;;
    --android-serial) android_serial="${2:?--android-serial needs a serial}"; shift 2 ;;
    --all-abis) all_abis=1; shift ;;
    -h|--help) usage; exit 0 ;;
    *) echo "run-all: unknown flag $1" >&2; usage >&2; exit 2 ;;
  esac
done

selected() {
  local name="$1"
  if [ -n "$only" ]; then
    [[ ",$only," == *",$name,"* ]]
    return
  fi
  case "$name" in
    expo-prebuild) [ "$expo_prebuild" -eq 1 ] ;;
    ios-presenter) [ -n "$ios_udid" ] ;;
    android-recovery) [ -n "$android_serial" ] ;;
    *) return 0 ;;
  esac
}

if [ -n "$only" ]; then
  IFS=',' read -r -a requested <<< "$only"
  for name in "${requested[@]}"; do
    [[ " ${all_checks[*]} " == *" $name "* ]] || { echo "run-all: unknown check $name" >&2; exit 2; }
  done
fi
if selected ios-presenter && [ -z "$ios_udid" ]; then
  echo "run-all: ios-presenter needs --ios-udid <udid>" >&2; exit 2
fi
if selected android-recovery && [ -z "$android_serial" ]; then
  echo "run-all: android-recovery needs --android-serial <serial>" >&2; exit 2
fi

log_dir="$package_dir/native-tests/logs/$(date +%Y%m%d-%H%M%S)"
mkdir -p "$log_dir"
echo "run-all: logs in $log_dir"

# The library pod's source files, as its podspec globs them. CocoaPods lists them in the Pods
# project, so a file added or removed takes a pod install to build.
pod_sources() {
  (cd "$package_dir" && find ios -type f \( -name '*.h' -o -name '*.m' -o -name '*.mm' -o -name '*.swift' \) | LC_ALL=C sort)
}
pod_sources_stamp="$demo_dir/ios/Pods/.react-native-app-auth-sources"

# The pods are stale when the lockfiles differ (CocoaPods' own check), when the Podfile or the
# library's podspec or Codegen spec changed after the last pod install, or when the library's source
# files differ from those at the last pod install this script ran.
pods_stale() {
  local ios_dir="$demo_dir/ios"
  local manifest="$ios_dir/Pods/Manifest.lock"
  [ -f "$manifest" ] || return 0
  cmp -s "$ios_dir/Podfile.lock" "$manifest" || return 0
  pod_sources | cmp -s - "$pod_sources_stamp" || return 0
  [ "$ios_dir/Podfile" -nt "$manifest" ] && return 0
  [ "$package_dir/react-native-app-auth.podspec" -nt "$manifest" ] && return 0
  [ "$package_dir/src/NativeRNAppAuth.ts" -nt "$manifest" ] && return 0
  return 1
}

host_abi() {
  case "$(uname -m)" in
    arm64) echo arm64-v8a ;;
    *) echo x86_64 ;;
  esac
}

# Gradle reads the SDK from ANDROID_HOME, ANDROID_SDK_ROOT or the demo's git-ignored local.properties.
# Agent shells often have none of these, so fall back to Android Studio's default location.
android_sdk_ready() {
  [ -n "${ANDROID_HOME:-}" ] || [ -n "${ANDROID_SDK_ROOT:-}" ] && return 0
  grep -qs '^sdk.dir=' "$demo_dir/android/local.properties" && return 0
  if [ -d "$HOME/Library/Android/sdk" ]; then
    export ANDROID_HOME="$HOME/Library/Android/sdk"
    echo "run-all: ANDROID_HOME=$ANDROID_HOME"
    return 0
  fi
  echo "run-all: no Android SDK. Set ANDROID_HOME or sdk.dir in examples/demo/android/local.properties."
  return 1
}

check_swift() { (cd "$package_dir" && yarn -s test:swift); }
check_redirects() { (cd "$package_dir" && yarn -s test:ios-redirects); }
check_kotlin() {
  android_sdk_ready || return 1
  rm -rf "$package_dir/android/build/kotlin"
  (cd "$demo_dir/android" && ./gradlew --console=plain :react-native-app-auth:testDebugUnitTest --rerun)
}
check_ios_build() {
  if pods_stale; then
    echo "run-all: Pods missing or stale, running pod install"
    (cd "$demo_dir/ios" && pod install) || return 1
    pod_sources > "$pod_sources_stamp"
  fi
  (cd "$demo_dir/ios" && xcodebuild -workspace Example.xcworkspace -scheme Example \
    -configuration Debug -destination 'generic/platform=iOS Simulator' \
    ARCHS="$(uname -m)" build)
}
check_android_build() {
  android_sdk_ready || return 1
  local abis=()
  [ "$all_abis" -eq 1 ] || abis=("-PreactNativeArchitectures=$(host_abi)")
  (cd "$demo_dir/android" && ./gradlew --console=plain :app:assembleDebug ${abis[@]+"${abis[@]}"})
}
check_expo_prebuild() { (cd "$package_dir" && yarn -s test:expo-prebuild); }
check_ios_presenter() { (cd "$package_dir" && yarn -s test:ios-presenter "$ios_udid"); }
check_android_recovery() { (cd "$package_dir" && yarn -s test:android-recovery "$android_serial"); }

results=()
failed=0
run_started=$SECONDS

for name in "${all_checks[@]}"; do
  if ! selected "$name"; then
    case "$name" in
      expo-prebuild) [ -z "$only" ] && results+=("SKIP  $name (pass --expo-prebuild)") ;;
      ios-presenter) [ -z "$only" ] && results+=("SKIP  $name (pass --ios-udid <udid>)") ;;
      android-recovery) [ -z "$only" ] && results+=("SKIP  $name (pass --android-serial <serial>)") ;;
    esac
    continue
  fi
  log="$log_dir/$name.log"
  echo "run-all: $name ..."
  started=$SECONDS
  "check_${name//-/_}" > "$log" 2>&1
  status=$?
  seconds=$((SECONDS - started))
  if [ "$status" -eq 0 ]; then
    line="PASS  $name (${seconds}s)"
  else
    line="FAIL  $name (${seconds}s, exit $status) $log"
    failed=$((failed + 1))
    tail -n 20 "$log" | sed 's/^/    /'
  fi
  echo "$line"
  results+=("$line")
done

echo
echo "run-all: summary ($((SECONDS - run_started))s, logs in $log_dir)"
printf '  %s\n' ${results[@]+"${results[@]}"}
[ "$failed" -eq 0 ] || { echo "run-all: $failed check(s) failed"; exit 1; }
echo "run-all: all selected checks passed"
