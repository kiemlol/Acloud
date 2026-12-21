#!/usr/bin/env bash
set -euo pipefail
tmp="$1"
bundle=build/paper-api-bundle.jar
read -r _ url hash < <(grep '^paper ' assets/runtime.lock)
[[ -f "$bundle" ]] || curl -fsSL --retry 3 "$url" -o "$bundle"
echo "$hash  $bundle" | sha256sum -c -
mkdir -p "$tmp"/{api,monitor}
unzip -qj "$bundle" 'META-INF/libraries/io/papermc/paper/paper-api/*.jar' 'META-INF/libraries/net/kyori/*/*.jar' -d "$tmp/api"
# Material exposes annotated Guava types. Only javac needs these dependencies.
while read -r name uri hash; do
  jar="build/metrics-$name.jar"
  [[ -f "$jar" ]] || curl -fsSL --retry 3 "https://repo.maven.apache.org/maven2/$uri" -o "$jar"
  echo "$hash  $jar" | sha256sum -c -
  cp "$jar" "$tmp/api/"
done < metrics/compile.lock
javac --release 21 -proc:none -cp "$tmp/api/*" -d "$tmp/monitor" metrics/Dashboard.java metrics/StartupWatch.java
jar cf "$tmp/assets/dashboard.jar" -C "$tmp/monitor" . -C metrics plugin.yml
