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
COMMIT=221d1de66c33292400c91cbd17e3121f72b04ea3
PATCH="$SANDBOX_ROOT/qa/math-optimization/target/swt-current-patch/swt-source-refinements.patch"
[[ "$OUTPUT/" != "$SWT_CHECKOUT/"* ]]
[[ ! -e "$OUTPUT/baseline" && ! -e "$OUTPUT/generated" ]]
[[ $(git -C "$SWT_CHECKOUT" rev-parse HEAD) == "$COMMIT" ]]
# Match the SWT submodule and its platform parent/target definition from the
# same integration build. Tycho reads extensions from the reactor root.
BUILD_ROOT="$(dirname "$SWT_CHECKOUT")"
RELENG="$BUILD_ROOT/releng"
RELENG_COMMIT=dd305292a3ee34b4f592bbb0fa7c36fb8646bb71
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
# Keep the pinned checkout and its target byte-for-byte unchanged. Only a confirmed
# retired repository permits a derived target with exactly the original IU versions.
RECOVERY=false
RECOVERY_TOOL="$SANDBOX_ROOT/qa/math-optimization/src/main/java/org/sandbox/math/qa/SwtOrbitRecovery.java"
if [[ "${SANDBOX_SWT_BASELINE_OFFLINE:-false}" != true ]]; then
  original_orbit=https://download.eclipse.org/tools/orbit/simrel/orbit-aggregation/milestone/S202610121234
  http_status=$(curl --silent --show-error --location --max-time 30 --retry 2 --output /dev/null --write-out "%{http_code}" "$original_orbit/p2.index") || http_status=transport-error
  printf "%s\n" "$http_status" > "$OUTPUT/orbit-original-http-status.txt"
  if [[ "$http_status" == 404 || "$http_status" == 410 ]]; then
    prereqs="$RELENG/eclipse.platform.releng.prereqs.sdk"
    destination="$BUILD_ROOT/eclipse.platform.releng.prereqs.sdk"
    cp "$prereqs/eclipse-sdk-prereqs.target" "$OUTPUT/original-eclipse-sdk-prereqs.target"
    java "$RECOVERY_TOOL" target "$OUTPUT/original-eclipse-sdk-prereqs.target" "$OUTPUT/recovered-eclipse-sdk-prereqs.target"
    if [[ -L "$destination" ]]; then
      [[ "$(realpath "$destination")" == "$(realpath "$prereqs")" ]]
      unlink "$destination"
      cp -a "$prereqs" "$destination"
    fi
    [[ "$(realpath "$destination")" != "$(realpath "$prereqs")" ]]
    cp "$OUTPUT/recovered-eclipse-sdk-prereqs.target" "$destination/eclipse-sdk-prereqs.target"
    sha256sum "$OUTPUT/original-eclipse-sdk-prereqs.target" "$OUTPUT/recovered-eclipse-sdk-prereqs.target" > "$OUTPUT/orbit-targets.sha256"
    git -C "$RELENG" diff --exit-code HEAD -- eclipse-platform-parent eclipse.platform.releng.prereqs.sdk
    RECOVERY=true
  fi
fi
printf "%s\n" "$RECOVERY" > "$OUTPUT/orbit-recovery.txt"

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
baseline_recovery_status=0
if [[ "$RECOVERY" == true ]]; then
  java "$RECOVERY_TOOL" record "$OUTPUT/baseline" "$HOME/.m2/repository" "$OUTPUT/baseline-recovered-jars.sha256" > "$OUTPUT/baseline-recovery.log" 2>&1 || baseline_recovery_status=$?
fi
git -C "$SWT_CHECKOUT" apply "$PATCH"
git -C "$SWT_CHECKOUT" diff --check
git -C "$SWT_CHECKOUT" diff --binary > "$OUTPUT/observed.patch"
run_upstream generated
generated_recovery_status=0
if [[ "$RECOVERY" == true ]]; then
  java "$RECOVERY_TOOL" record "$OUTPUT/generated" "$HOME/.m2/repository" "$OUTPUT/generated-recovered-jars.sha256" > "$OUTPUT/generated-recovery.log" 2>&1 || generated_recovery_status=$?
fi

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
[[ "$baseline_recovery_status" == 0 ]]
[[ "$generated_recovery_status" == 0 ]]
if [[ "$RECOVERY" == true ]]; then
  cmp "$OUTPUT/baseline-recovered-jars.sha256" "$OUTPUT/generated-recovered-jars.sha256"
fi
