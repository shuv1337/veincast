#!/bin/sh
# Build a clean, commit-addressed Linux user-local archive.
set -eu
cd "$(dirname "$0")/.."
test -z "$(git status --porcelain)" || { echo "Commit the source before packaging." >&2; exit 1; }
BLOOD=${BLOOD:-blood}
revision=$(git rev-parse HEAD)
"$BLOOD" --version | grep -F '0.0.28' >&2
"$BLOOD" build veincast.main --release -o out/veincast >&2
stage=$(mktemp -d)
trap 'rm -r "$stage"' EXIT
install -d "$stage/bin" "$stage/server" "$stage/share/icons" "$stage/share/licenses"
install -m755 out/veincast "$stage/bin/veincast"
install -m755 tools/paired-launch.py "$stage/bin/veincast-launch"
install -m644 server/scrcpy-server-v5.2 server/veincast-agent.jar server/LICENSE "$stage/server/"
install -m644 LICENSE NOTICE "$stage/share/licenses/"
install -m644 pkg/transfuse/LICENSE "$stage/share/licenses/transfuse-LICENSE"
install -m644 branding/icon/veincast-256.png "$stage/share/icons/veincast.png"
install -m644 README.md FORK.md "$stage/"
printf '%s\n' "$revision" > "$stage/REVISION"
archive="$PWD/out/veincast-linux-$(uname -m)-$revision.tar.gz"
tar -C "$stage" -czf "$archive" .
printf '%s\n' "$archive"
