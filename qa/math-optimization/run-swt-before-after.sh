#!/usr/bin/env bash
# Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0
# Process adapter only: mathematical/source checks and XML comparison stay in JUnit.
set -euo pipefail
if (($# != 3)); then
  echo 'Usage: run-swt-before-after.sh SWT_CHECKOUT OUTPUT_DIRECTORY MAVEN' >&2
  exit 2
fi
SANDBOX_ROOT=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd -P)
SWT_CHECKOUT=$(cd "$1" && pwd -P)
mkdir -p "$2"
OUTPUT=$(cd "$2" && pwd -P)
MAVEN=$3
COMMIT=16080ee4c2ef7af8d1bb9369a2e0e8062b5145d0
PATCH="$SANDBOX_ROOT/qa/math-optimization/target/swt-current-patch/swt-source-refinements.patch"
[[ "$OUTPUT/" != "$SWT_CHECKOUT/"* ]]
[[ ! -e "$OUTPUT/baseline" && ! -e "$OUTPUT/generated" ]]
[[ $(git -C "$SWT_CHECKOUT" rev-parse HEAD) == "$COMMIT" ]]
# Match the SWT submodule and its platform parent/target definition from the
# same release. Tycho reads extensions from the reactor root.
BUILD_ROOT="$(dirname "$SWT_CHECKOUT")"
RELENG="$BUILD_ROOT/releng"
RELENG_COMMIT=390701ac18f24f89c1348d7aab356b24e0ebaa14
[[ $(git -C "$RELENG" rev-parse HEAD) == "$RELENG_COMMIT" ]]
[[ $(git -C "$RELENG" rev-parse HEAD:eclipse.platform.swt) == "$COMMIT" ]]
git -C "$RELENG" diff --exit-code HEAD -- eclipse-platform-parent eclipse.platform.releng.prereqs.sdk
printf '%s\n' "$RELENG_COMMIT" > "$OUTPUT/releng-commit.txt"
sha256sum "$RELENG/eclipse-platform-parent/pom.xml" \
  "$RELENG/eclipse.platform.releng.prereqs.sdk/eclipse-sdk-prereqs.target" > "$OUTPUT/platform-build-inputs.sha256"
for input in "$RELENG/eclipse-platform-parent" "$RELENG/eclipse.platform.releng.prereqs.sdk" "$SWT_CHECKOUT/.mvn"; do
  destination="$BUILD_ROOT/$(basename "$input")"
  if [[ ! -e "$destination" && ! -L "$destination" ]]; then
    ln -s "$input" "$destination"
  fi
  diff -qr "$input" "$destination"
done
# The release target uses the Orbit 4.42 release repository. Keep the
# checked-out target unchanged; the retired October-milestone recovery is
# retained in SwtOrbitRecovery for the historical cohort only.
RUNTIME_TOOL="$SANDBOX_ROOT/qa/math-optimization/src/main/java/org/sandbox/math/qa/SwtOrbitRecovery.java"

REACTOR="$BUILD_ROOT/swt-reactor.xml"
TEMPLATE="$SANDBOX_ROOT/qa/math-optimization/swt-reactor.xml"
if [[ ! -e "$REACTOR" && ! -L "$REACTOR" ]]; then
  cp "$TEMPLATE" "$REACTOR"
fi
cmp "$TEMPLATE" "$REACTOR"
git -C "$SWT_CHECKOUT" diff --exit-code HEAD --
test -s "$PATCH"
git -C "$SWT_CHECKOUT" apply --check "$PATCH"
git -C "$SWT_CHECKOUT" rev-parse HEAD > "$OUTPUT/upstream-commit.txt"
git -C "$SANDBOX_ROOT" rev-parse HEAD > "$OUTPUT/sandbox-commit.txt"
java -version > "$OUTPUT/java-version.txt" 2>&1
sha256sum "$PATCH" > "$OUTPUT/patch.sha256"
cp "$PATCH" "$OUTPUT/applied.patch"
printf '{"renames":{},"allowedMissing":[],"allowedAdded":[]}\n' > "$OUTPUT/mapping.json"

run_upstream() {
  local phase=$1
  local destination="$OUTPUT/$phase"
  mkdir -p "$destination"
  local -a command=(
    dbus-run-session -- xvfb-run -a -s '-screen 0 1024x768x24 -noreset'
    "$MAVEN" --batch-mode --errors --no-transfer-progress --no-snapshot-updates
    -f "$REACTOR" "-Dswt.source=$(basename "$SWT_CHECKOUT")"
    -Declipse-sdk-repo=https://download.eclipse.org/eclipse/updates/4.42/R-4.42-202611252300/
    -Pbuild-individual-bundles -DforkCount=1 -DskipNativeTests=false
    -Dtycho.baseline.replace=none --fail-at-end clean verify
  )
  # Maven's no-snapshot-updates flag does not freeze the upstream P2 composite.
  # An explicitly preloaded historical repository can also be used for the
  # unchanged baseline. An incomplete cache must fail, not change the target.
  if [[ "$phase" == generated || "${SANDBOX_SWT_BASELINE_OFFLINE:-false}" == true ]]; then
    command+=(--offline)
  else
    # The release parent also consults eclipse-hosted for ordinary Maven roots in the SDK target.
    # Match the Resolver transport settings used for the pinned JDT UI release build.
    command+=("-Dorg.slf4j.simpleLogger.log.org.eclipse.aether.internal.impl.DefaultArtifactResolver=debug")
    local repo_id
    for repo_id in tycho-snapshots eclipse-snapshots eclipse-cbi eclipse-hosted; do
      command+=("-Daether.connector.http.retryHandler.intervalMax.$repo_id=5000"
                "-Daether.transport.http.retryHandler.intervalMax.$repo_id=5000")
    done
  fi
  printf '%q ' "${command[@]}" > "$OUTPUT/$phase-command.txt"
  printf '\n' >> "$OUTPUT/$phase-command.txt"
  local status=0
  (cd "$SWT_CHECKOUT" && "${command[@]}") > "$OUTPUT/$phase-maven.log" 2>&1 || status=$?
  printf '%s\n' "$status" > "$OUTPUT/$phase-exit-code.txt"
  # Retain all upstream JUnit reports with their module paths, even after failure.
  while IFS= read -r -d '' report; do
    mkdir -p "$destination/$(dirname "$report")"
    cp "$SWT_CHECKOUT/$report" "$destination/$report"
  done < <(cd "$SWT_CHECKOUT" && rg --files --hidden --no-ignore -0 -g '**/target/surefire-reports/TEST-*.xml')
}

run_upstream baseline
baseline_runtime_status=0
java "$RUNTIME_TOOL" cohort "$OUTPUT/baseline" "$HOME/.m2/repository" "$OUTPUT/baseline-runtime-jars.sha256" > "$OUTPUT/baseline-runtime.log" 2>&1 || baseline_runtime_status=$?
git -C "$SWT_CHECKOUT" apply "$PATCH"
git -C "$SWT_CHECKOUT" diff --check
git -C "$SWT_CHECKOUT" diff --binary > "$OUTPUT/observed.patch"
run_upstream generated
generated_runtime_status=0
java "$RUNTIME_TOOL" cohort "$OUTPUT/generated" "$HOME/.m2/repository" "$OUTPUT/generated-runtime-jars.sha256" > "$OUTPUT/generated-runtime.log" 2>&1 || generated_runtime_status=$?

comparison_status=0
(cd "$SANDBOX_ROOT" && "$MAVEN" --batch-mode --no-transfer-progress \
  -f qa/math-optimization/pom.xml \
  '-Dtest=JUnitXmlInventoryComparatorTest#configuredUpstreamEvidenceIsComparedByMaven,SwtUpstreamInventoryTest#configuredSwtModulesPreserveExecutedTests' \
  -Dsandbox.math.swt.upstream=true \
  "-Dsandbox.junit.inventory.baseline=$OUTPUT/baseline" \
  "-Dsandbox.junit.inventory.migrated=$OUTPUT/generated" \
  "-Dsandbox.junit.inventory.mapping=$OUTPUT/mapping.json" \
  "-Dsandbox.junit.inventory.output=$OUTPUT/test-inventory-comparison.json" \
  test) > "$OUTPUT/inventory-comparison.log" 2>&1 || comparison_status=$?
printf '%s\n' "$comparison_status" > "$OUTPUT/inventory-comparison-exit-code.txt"
[[ "$(cat "$OUTPUT/baseline-exit-code.txt")" == 0 ]]
[[ "$(cat "$OUTPUT/generated-exit-code.txt")" == 0 ]]
[[ "$comparison_status" == 0 ]]
[[ "$baseline_runtime_status" == 0 ]]
[[ "$generated_runtime_status" == 0 ]]
cmp "$OUTPUT/baseline-runtime-jars.sha256" "$OUTPUT/generated-runtime-jars.sha256"
