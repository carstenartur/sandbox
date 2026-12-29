#!/usr/bin/env bash
# SPDX-License-Identifier: EPL-2.0
set -euo pipefail
fixture=$(cd "$(dirname "$0")/maven" && pwd)
cli=$(cd "${1:?Pass the extracted CLI directory}" && pwd)
shift
work=$(mktemp -d "${TMPDIR:-/tmp}/sandbox-tycho.XXXXXXXX")
printf 'Maven probe output in %s\n' "$work"
cd "$work"
cp -R "$fixture"/{pom.xml,src,META-INF,build.properties} .
cp "$fixture/classpath.xml" .classpath
cp "$fixture/project.xml" .project
mkdir .settings
cp "$fixture/compiler.prefs" .settings/org.eclipse.jdt.core.prefs
printf '%s\n' 'eclipse.preferences.version=1' 'encoding/<project>=UTF-8' > .settings/org.eclipse.core.resources.prefs
ln -s "$cli/plugins" plugins
printf '%s\n' '<target name="Sandbox CLI"><locations><location path="'"$work"'/plugins" type="Directory"/></locations></target>' > local.target
source_file=src/demo/Demo.java
javac -Xlint:all -Werror -d original "$source_file"
for pass in first second; do
  mvn -B -ntp -Dtycho.localArtifacts=ignore "$@" org.eclipse.tycho:tycho-cleancode-plugin:5.0.4:cleanup 2>&1 | tee "$pass.log"
  if grep -Fq '[ERROR]' "$pass.log"; then exit 1; fi
  grep -Fq 'return StandardCharsets.UTF_8;' "$source_file"
  javac -Xlint:all -Werror -d "$pass" "$source_file"
  cp "$source_file" "$pass.java"
done
cmp first.java second.java
echo 'Tycho applied the edit. The second pass produced identical Java source.'
