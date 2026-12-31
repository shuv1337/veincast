#!/bin/sh
# Builds server/veincast-agent.jar. Needs a JDK and the Android SDK (platform 36, build-tools 36.0.0).
set -eu
here=$(cd "$(dirname "$0")" && pwd)
sdk=${ANDROID_HOME:-$HOME/Android/Sdk}
output=${1:-"$here/../server/veincast-agent.jar"}
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
javac --release 17 -Xlint:-options -cp "$sdk/platforms/android-36/android.jar" -d "$work/classes" "$here"/*.java
"$sdk/build-tools/36.0.0/d8" --release --min-api 30 --lib "$sdk/platforms/android-36/android.jar" --output "$work/agent.jar" "$work"/classes/veincast/*.class
mv "$work/agent.jar" "$output"
