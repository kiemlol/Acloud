#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
work=$(mktemp -d "$PWD/build/test.XXXXXXXX")
trap 'find "$work" -depth -delete' EXIT
classpath="$work:$PWD/build/deps/*"
javac -Xlint:-options --release 8 -encoding UTF-8 -cp "$classpath" -d "$work" src/online/j2mc/acloud/{Installer,FilesHelper,Tunnel,Readings,BedrockTunnel,Crossplay,UpdateStop,PaperStartup}.java tests/*.java
javac --release 21 -encoding UTF-8 -d "$work" metrics/StartupWatch.java tests/metrics/StartupWatchTest.java
java -cp "$classpath" online.j2mc.dashboard.StartupWatchTest
java -cp "$classpath" online.j2mc.acloud.ReadingsTest
java -cp "$classpath" online.j2mc.acloud.UpdateStopTest
java -cp "$classpath" online.j2mc.acloud.CrossplayTest "$work/profiles"
java -cp "$classpath" online.j2mc.acloud.PluginTest "$work/test-world"
node tests/tunnel.mjs "$classpath"
if [[ ${1:-} == --runtime ]]; then
    # Downloads verified Java, Paper and server artifacts. No EULA acceptance.
    java -cp "$classpath" online.j2mc.acloud.RuntimeTest "$work/runtime"
fi
