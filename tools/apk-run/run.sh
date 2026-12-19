#!/usr/bin/env bash
# Runs the app's APK in Robolectric (a simulated Android 14 on the JVM) with APK-Runner
# (https://github.com/nochem-fm/APK-Runner-tool): opens the app, types the requests of a scenario file into the command
# bar, checks every answer and takes screenshots. Docs: docs/dev/testing.md §4.
#
#   tools/apk-run/run.sh                        the debug APK (built first) with tools/apk-run/typed-requests.json
#   tools/apk-run/run.sh --release              the release APK, shrunk by R8 as users get it (built first)
#   tools/apk-run/run.sh --apk PATH             any APK
#   tools/apk-run/run.sh --scenarios FILE       another scenario file
#   tools/apk-run/run.sh --smoke                open the app and explore it, instead of the scenarios
#
# APK-Runner is fetched once into $APKRUN_HOME (default ~/.cache/apk-runner-tool) at a pinned commit ($APKRUN_REF), and
# its first run downloads about 0.6 GB of Robolectric dependencies. The report and screenshots go to
# $APKRUN_HOME/apk-runner/apkrun-report/<apk name>/; the last lines printed name them. The exit status is APK-Runner's:
# 0 when every scenario passed.
set -euo pipefail

ROOT=$(cd "$(dirname "$0")/../.." && pwd)
TOOL_URL=https://github.com/nochem-fm/apk-runner-tool
TOOL_REF=${APKRUN_REF:-ff8be9e5c56230fcac5dadb7adb2470ec1d3f28e} # apkrun 1.1.33, checked with this app on 2026-12-19
TOOL_DIR=${APKRUN_HOME:-$HOME/.cache/apk-runner-tool}

apk=""
variant=debug
scenarios="$ROOT/tools/apk-run/typed-requests.json"
smoke=false
while [ $# -gt 0 ]; do
  case "$1" in
    --release) variant=release ;;
    --apk) apk=$2; shift ;;
    --scenarios) scenarios=$2; shift ;;
    --smoke) smoke=true ;;
    -h | --help) sed -n '2,16p' "$0" | sed 's/^# \{0,1\}//'; exit 0 ;;
    *) echo "run.sh: unknown argument '$1' (--help lists them)" >&2; exit 2 ;;
  esac
  shift
done

# APK-Runner at the pinned commit. Git runs from / so that nothing in the current folder can stand in for the URL.
if [ "$(git -C "$TOOL_DIR" rev-parse HEAD 2> /dev/null || true)" != "$TOOL_REF" ]; then
  echo "run.sh: fetching APK-Runner $TOOL_REF into $TOOL_DIR"
  rm -rf "$TOOL_DIR"
  mkdir -p "$TOOL_DIR"
  (cd / && git -C "$TOOL_DIR" init -q && git -C "$TOOL_DIR" fetch -q --depth 1 "$TOOL_URL" "$TOOL_REF" &&
    git -C "$TOOL_DIR" checkout -q FETCH_HEAD)
fi

if [ -z "$apk" ]; then
  if [ "$variant" = release ]; then
    (cd "$ROOT" && ./gradlew -q :android:app:assembleRelease)
    apk=$(find "$ROOT/android/app/build/outputs/apk/release" -name '*.apk' | head -n 1)
  else
    (cd "$ROOT" && ./gradlew -q :android:app:assembleDebug)
    apk="$ROOT/android/app/build/outputs/apk/debug/app-debug.apk"
  fi
fi
if [ ! -f "$apk" ]; then
  echo "run.sh: no APK at '$apk'" >&2
  exit 2
fi
apk=$(realpath "$apk")
scenarios=$(realpath "$scenarios")

cd "$TOOL_DIR/apk-runner"
if $smoke; then
  exec python3 apkrun smoke "$apk" --locale he --screens --explore
fi
exec python3 apkrun run "$apk" "$scenarios" --screens --locale he
