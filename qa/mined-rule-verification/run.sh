#!/usr/bin/env bash
# SPDX-License-Identifier: EPL-2.0
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
cli=$(cd "${1:?Supply the extracted Sandbox 1.3.12 CLI directory}" && pwd)
console=$(realpath "${2:?Supply junit-platform-console-standalone-6.1.3.jar}")
annotations=$(realpath "${3:?Supply error_prone_annotations-2.48.0.jar}")
input=
if [[ $# -eq 4 ]]; then input=$(realpath "$4"); elif [[ $# -ne 3 ]]; then exit 2; fi
cd "$here"
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
mkdir "$work/libs" "$work/classes"
p="$cli/plugins"
unzip -jo "$p/sandbox_math_cleanup_1.3.12.jar" 'lib/*.jar' -d "$work/libs" >/dev/null
echo "5055f8b42a6e413babae1ab0f53b1ebab4d14470eba700321a2e9ee0f000df66  $work/libs/regelsuche-optimization-sdk.jar" | sha256sum -c
cp="$console:$annotations:$work/libs/*:$p/*"
# The six existing Eclipse license banners are parsed as unattached Javadocs by javac 25.
mining=../../sandbox_mining_core/src/main/java
javac -proc:none -Xlint:all,-path,-dangling-doc-comments -Werror -encoding UTF-8 -cp "$cp" -d "$work/classes" \
  -sourcepath "$mining" "$mining/org/sandbox/mining/core/candidate/CandidateVerifier.java"
javac -proc:none -Xlint:all,-path -Werror -encoding UTF-8 -cp "$work/classes:$cp" -d "$work/classes" ArithmeticReview.java MinedRuleTest.java
if [[ -n "$input" ]]; then
  java -Xmx160m -cp "$work/classes:$cp" ArithmeticReview "$input"
  exit
fi
java -Xmx160m -cp "$work/classes:$cp" org.junit.platform.console.ConsoleLauncher execute \
  --include-engine junit-jupiter --select-class MinedRuleTest --fail-if-no-tests --disable-ansi-colors
