#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
work=$(mktemp -d "$PWD/build/test.XXXXXXXX")
trap 'find "$work" -depth -delete' EXIT
# org.json is provided by Android on-device and used only by host tests here.
mkdir -p build/test-deps
while read -r name uri hash; do
    jar="build/test-deps/$name.jar"
    [[ -f $jar ]] || curl -fsSL --retry 3 "https://repo.maven.apache.org/maven2/$uri" -o "$jar"
    echo "$hash  $jar" | sha256sum -c -
done < tests/dependencies.lock
classpath="$work:$PWD/build/deps/*:$PWD/build/test-deps/*"
javac -Xlint:-options --release 8 -encoding UTF-8 -cp "$classpath" -d "$work" src/online/j2mc/acloud/{Installer,FilesHelper,Tunnel,Readings,BedrockTunnel,Crossplay,UpdateStop,PaperStartup,Account,SessionCodec,ServerFiles,BackupStore,RestoreTransaction,WorldLocks,PlayerSnapshot,PlayerCommands,MetricHistory,LocalImport,FileWorkspace,RestartPlan,EditorText,PluginJar,PluginCatalog}.java tests/*.java
javac --release 21 -encoding UTF-8 -d "$work" metrics/StartupWatch.java tests/metrics/StartupWatchTest.java
java -cp "$classpath" online.j2mc.dashboard.StartupWatchTest
java -cp "$classpath" online.j2mc.acloud.AccountTest "$work"
java -cp "$classpath" online.j2mc.acloud.AccountActionsTest
python3 tests/test_launcher.py
java -cp "$classpath" online.j2mc.acloud.ManagementTest "$work/management"
java -cp "$classpath" online.j2mc.acloud.FileWorkspaceTest "$work/file-workspace"
java -cp "$classpath" online.j2mc.acloud.LocalImportTest "$work/local-import"
java -cp "$classpath" online.j2mc.acloud.ReadingsTest
java -cp "$classpath" online.j2mc.acloud.UpdateStopTest
java -cp "$classpath" online.j2mc.acloud.CrossplayTest "$work/profiles"
java -cp "$classpath" online.j2mc.acloud.PluginTest "$work/test-world"
java -cp "$classpath" online.j2mc.acloud.PluginShopTest "$work/plugin-shop"
node tests/tunnel.mjs "$classpath"
if [[ ${1:-} == --runtime ]]; then
    # Downloads verified Java, Paper and server artifacts. No EULA acceptance.
    java -cp "$classpath" online.j2mc.acloud.RuntimeTest "$work/runtime"
fi
