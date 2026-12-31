#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
BLOOD=${BLOOD:-blood}
"$BLOOD" --version | grep -F '0.0.28'
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
javac --release 17 -d "$work" agent/Launchers.java tests/LaunchersTest.java
java -cp "$work" veincast.LaunchersTest
sh agent/build.sh "$work/rebuilt.jar"
cmp "$work/rebuilt.jar" server/veincast-agent.jar
"$BLOOD" test app/keys_tv_tests.blood --engine native
"$BLOOD" build veincast.main --release -o out/veincast
out/veincast --help | grep -F -- '--tv'
# The compatible boundary must remain intact.
grep -F 'name: "veincast"' app/package.blood
grep -F 'VERSION: str = "5.2"' app/server.blood
grep -F 'VEINCAST_SERVER' app/server.blood
grep -F 'VEINCAST_AGENT' app/agent.blood
test "$(sha256sum server/scrcpy-server-v5.2 | cut -d' ' -f1)" = 24c077cb675b72adfa759e9d46a561585201a999fba172e196de85c71aae7e56
test -s LICENSE
test -s NOTICE
test -s server/LICENSE
test -s pkg/transfuse/LICENSE
