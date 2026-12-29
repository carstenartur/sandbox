#!/usr/bin/env bash
# SPDX-License-Identifier: EPL-2.0
# Run with Java 25 and an available display. Each pass gets an empty workspace.
set -euo pipefail
probe=$(cd "$(dirname "$0")/probe" && pwd)
cli=$(cd "${1:?Pass the extracted CLI directory}" && pwd)
work=$(mktemp -d "${TMPDIR:-/tmp}/tycho-cleanup.XXXXXXXX")
printf 'Probe output: %s\n' "$work"
cp "${2:?Pass tycho-cleancode-plugin-5.0.4.jar}" "$work/plugin.jar"
cp "${3:?Pass tycho-eclipse-plugin-5.0.4.jar}" "$work/launch.jar"
cd "$work"
sha256sum --check <<'HASHES'
826f252dc28157f100b6a9c35cf4af2765ace00d91f6d04191e5d47aa86d4087  plugin.jar
275d9acfef147c61fb3a03460ccd86f4b251b401a6c13dbd34acbf59763346ac  launch.jar
HASHES
mkdir classes
javac -proc:none -Xlint:all,-path -Werror -cp "plugin.jar:launch.jar:$cli/plugins/*" -d classes "$probe/ProbeTest.java"
jar cfm probe.jar "$probe/MANIFEST.MF" -C classes . -C "$probe" plugin.xml plugin.jar launch.jar
extra=()
if [[ -n ${JAVA_BASE_API:-} ]]; then extra+=("-Dprobe.api=$JAVA_BASE_API"); fi
for pass in first second; do
  config="$work/$pass/config"
  registry=org.eclipse.equinox.simpleconfigurator
  mkdir -p "$config/$registry"
  cp "$cli/configuration/config.ini" "$config/"
  cp "$cli/configuration/$registry/bundles.info" "$config/$registry/"
  echo "qa.tycho.probe,1.0.0,file:$work/probe.jar,4,false" >> "$config/$registry/bundles.info"
  java "${extra[@]}" -jar "$cli"/plugins/org.eclipse.equinox.launcher_*.jar \
    -install "$cli" -clean -nosplash -consoleLog -application qa.tycho.probe.run \
    -configuration "$config" -data "$work/$pass/workspace"
  extra+=("-Dprobe.previous=$work/first/sample/src/Sample.java")
done
