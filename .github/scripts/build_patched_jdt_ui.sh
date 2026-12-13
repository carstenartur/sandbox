#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)
CONFIG_FILE=${PATCHED_JDT_UI_CONFIG:-"$ROOT_DIR/.github/patched-jdt-ui.env"}
OUTPUT_DIR=${1:-"$ROOT_DIR/target/patched-jdt-ui"}
BUILD_DIR=${PATCHED_JDT_UI_WORK_DIR:-"${RUNNER_TEMP:-${TMPDIR:-/tmp}}/patched-jdt-ui-source"}
WORK_DIR="$BUILD_DIR/eclipse.jdt.ui"
RELENG_DIR="$BUILD_DIR/releng"

if [[ ! -f "$CONFIG_FILE" ]]; then
  echo "Missing patch configuration: $CONFIG_FILE" >&2
  exit 1
fi
# shellcheck disable=SC1090
source "$CONFIG_FILE"

: "${PATCHED_JDT_UI_REPOSITORY:?missing PATCHED_JDT_UI_REPOSITORY}"
: "${PATCHED_JDT_UI_COMMIT:?missing PATCHED_JDT_UI_COMMIT}"
: "${PATCHED_JDT_UI_EXPECTED_PARENT:?missing PATCHED_JDT_UI_EXPECTED_PARENT}"
: "${PATCHED_JDT_UI_BUNDLE:?missing PATCHED_JDT_UI_BUNDLE}"
: "${PATCHED_JDT_UI_EXPECTED_BASE_VERSION:?missing PATCHED_JDT_UI_EXPECTED_BASE_VERSION}"
: "${PATCHED_JDT_UI_RELENG_REPOSITORY:?missing PATCHED_JDT_UI_RELENG_REPOSITORY}"
: "${PATCHED_JDT_UI_RELENG_COMMIT:?missing PATCHED_JDT_UI_RELENG_COMMIT}"
: "${PATCHED_JDT_UI_PARENT_SHA256:?missing PATCHED_JDT_UI_PARENT_SHA256}"
: "${PATCHED_JDT_UI_PREREQS_SHA256:?missing PATCHED_JDT_UI_PREREQS_SHA256}"
: "${PATCHED_JDT_UI_SDK_REPOSITORY:?missing PATCHED_JDT_UI_SDK_REPOSITORY}"

if [[ ! "$PATCHED_JDT_UI_COMMIT" =~ ^[0-9a-f]{40}$ ]]; then
  echo "PATCHED_JDT_UI_COMMIT must be an immutable 40-character SHA" >&2
  exit 1
fi
if [[ ! "$PATCHED_JDT_UI_EXPECTED_PARENT" =~ ^[0-9a-f]{40}$ ]]; then
  echo "PATCHED_JDT_UI_EXPECTED_PARENT must be an immutable 40-character SHA" >&2
  exit 1
fi
if [[ ! "$PATCHED_JDT_UI_RELENG_COMMIT" =~ ^[0-9a-f]{40}$ ]]; then
  echo "PATCHED_JDT_UI_RELENG_COMMIT must be an immutable 40-character SHA" >&2
  exit 1
fi

for command in "$ROOT_DIR/mvnw" git java javap python3 sha256sum; do
  command -v "$command" >/dev/null || { echo "Missing required command: $command" >&2; exit 1; }
done

rm -rf "$BUILD_DIR" "$OUTPUT_DIR"
mkdir -p "$WORK_DIR" "$RELENG_DIR" "$OUTPUT_DIR/plugins"

# Keep the release parent and target in the reactor, independent of snapshot retention.
git -C "$RELENG_DIR" init -q
git -C "$RELENG_DIR" remote add origin "$PATCHED_JDT_UI_RELENG_REPOSITORY"
git -C "$RELENG_DIR" fetch --depth=1 origin "$PATCHED_JDT_UI_RELENG_COMMIT"
git -C "$RELENG_DIR" checkout --detach -q FETCH_HEAD
[[ $(git -C "$RELENG_DIR" rev-parse HEAD) == "$PATCHED_JDT_UI_RELENG_COMMIT" ]] || exit 1
cp -R "$RELENG_DIR/eclipse-platform-parent" "$RELENG_DIR/eclipse.platform.releng.prereqs.sdk" "$BUILD_DIR/"
printf '%s  %s\n' \
  "$PATCHED_JDT_UI_PARENT_SHA256" "$BUILD_DIR/eclipse-platform-parent/pom.xml" \
  "$PATCHED_JDT_UI_PREREQS_SHA256" "$BUILD_DIR/eclipse.platform.releng.prereqs.sdk/eclipse-sdk-prereqs.target" \
  | sha256sum --check --strict
cp "$ROOT_DIR/.github/patched-jdt-ui-reactor.xml" "$BUILD_DIR/pom.xml"

git -C "$WORK_DIR" init -q
git -C "$WORK_DIR" remote add origin "$PATCHED_JDT_UI_REPOSITORY"
git -C "$WORK_DIR" fetch --depth=1 origin "$PATCHED_JDT_UI_COMMIT"
git -C "$WORK_DIR" checkout --detach -q FETCH_HEAD
ACTUAL_COMMIT=$(git -C "$WORK_DIR" rev-parse HEAD)
if [[ "$ACTUAL_COMMIT" != "$PATCHED_JDT_UI_COMMIT" ]]; then
  echo "Checked out $ACTUAL_COMMIT instead of $PATCHED_JDT_UI_COMMIT" >&2
  exit 1
fi
# Read the immutable commit object: HEAD^ is unavailable in a depth-one clone.
# More than one parent produces multiple lines and also fails this exact check.
ACTUAL_PARENT=$(git -C "$WORK_DIR" cat-file -p HEAD | sed -n 's/^parent //p')
if [[ "$ACTUAL_PARENT" != "$PATCHED_JDT_UI_EXPECTED_PARENT" ]]; then
  echo "Unexpected patch parent(s): $ACTUAL_PARENT; expected $PATCHED_JDT_UI_EXPECTED_PARENT" >&2
  exit 1
fi

PRODUCTION_SOURCE='org.eclipse.jdt.ui/core extension/org/eclipse/jdt/internal/corext/fix/CleanUpRefactoring.java'
SCOPE_TEST='org.eclipse.jdt.ui.tests/ui/org/eclipse/jdt/ui/tests/quickfix/MultiFileCleanUpScopeExpansionTest.java'
PREVIEW_TEST='org.eclipse.jdt.ui.tests/ui/org/eclipse/jdt/ui/tests/quickfix/CoordinatedCleanUpPreviewTest.java'
IMPORT_TEST='org.eclipse.jdt.ui.tests/ui/org/eclipse/jdt/ui/tests/core/ImportOrganizeTest25.java'
SYNC_MANIFEST='.github/fork-specific-files.txt'
for path in "$PRODUCTION_SOURCE" "$SCOPE_TEST" "$PREVIEW_TEST" "$IMPORT_TEST" "$SYNC_MANIFEST"; do
  [[ -f "$WORK_DIR/$path" ]] || { echo "Pinned source revision is missing $path" >&2; exit 1; }
done
grep -Fq 'EXPAND_CLEAN_UP_SCOPE_METHOD' "$WORK_DIR/$PRODUCTION_SOURCE"
grep -Fq 'MultiFileCleanUpScopeExpansionTest' "$WORK_DIR/$SCOPE_TEST"
grep -Fq "$PRODUCTION_SOURCE" "$WORK_DIR/$SYNC_MANIFEST"
grep -Fq "$SCOPE_TEST" "$WORK_DIR/$SYNC_MANIFEST"
grep -Fq "$PREVIEW_TEST" "$WORK_DIR/$SYNC_MANIFEST"
grep -Fq "$IMPORT_TEST" "$WORK_DIR/$SYNC_MANIFEST"

# Stage the Sandbox-owned descriptor hook against the verified, immutable fork checkout.
DESCRIPTOR_PATCH="$ROOT_DIR/.github/patches/coordinated-cleanup-descriptor.patch"
git -C "$WORK_DIR" apply --unidiff-zero --check "$DESCRIPTOR_PATCH"
git -C "$WORK_DIR" apply --unidiff-zero "$DESCRIPTOR_PATCH"
DESCRIPTOR_PATCH_SHA256=$(sha256sum "$DESCRIPTOR_PATCH" | awk '{print $1}')
export DESCRIPTOR_PATCH_SHA256

# Retain upstream's Tycho bootstrap for bundles whose POMs are generated.
cp -R "$WORK_DIR/.mvn" "$BUILD_DIR/"
# The pinned parent and JDT build profile use Eclipse repositories before Central.
# Try the next repository when one of these endpoints requests a longer retry delay.
retry_options=()
for repo_id in tycho-snapshots eclipse-snapshots eclipse-cbi eclipse-hosted; do
  # Maven Resolver 1.x (Maven 3.9) and 2.x (Maven 3.10) use different property names.
  retry_options+=("-Daether.connector.http.retryHandler.intervalMax.$repo_id=5000"
                  "-Daether.transport.http.retryHandler.intervalMax.$repo_id=5000")
done
# Build and test the same patched reactor. Run under a desktop display (Xvfb in CI).
set +e
"$ROOT_DIR/mvnw" --batch-mode --errors --update-snapshots -ntp "${retry_options[@]}" -f "$BUILD_DIR/pom.xml" \
  -Pbuild-individual-bundles \
  -pl ":$PATCHED_JDT_UI_BUNDLE,:org.eclipse.jdt.ui.tests" -am \
  -Declipse-sdk-repo="$PATCHED_JDT_UI_SDK_REPOSITORY" \
  -Dtest=ImportOrganizeTest25,CoordinatedCleanUpPreviewTest,MultiFileCleanUpScopeExpansionTest \
  -DfailIfNoTests=true -DskipTests=false -Dmaven.test.skip=false \
  clean verify
build_status=$?
set -e

# Retain native diagnostics even when Maven fails; never publish an untested bundle.
TEST_OUTPUT="$OUTPUT_DIR/test-results"
mkdir -p "$TEST_OUTPUT"
TEST_TARGET="$WORK_DIR/org.eclipse.jdt.ui.tests/target"
if [[ -d "$TEST_TARGET/surefire-reports" ]]; then
  cp -R "$TEST_TARGET/surefire-reports/." "$TEST_OUTPUT/"
fi
if [[ -f "$TEST_TARGET/work/data/.metadata/.log" ]]; then
  cp "$TEST_TARGET/work/data/.metadata/.log" "$TEST_OUTPUT/workbench.log"
fi
if (( build_status != 0 )); then
  exit "$build_status"
fi
java "$ROOT_DIR/.github/scripts/VerifyPatchedJdtUiTestReports.java" "$TEST_OUTPUT" \
  | tee "$TEST_OUTPUT/native-regressions.txt"

mapfile -t candidates < <(find "$WORK_DIR/$PATCHED_JDT_UI_BUNDLE/target" -maxdepth 1 -type f \
  -name "$PATCHED_JDT_UI_BUNDLE-*.jar" \
  ! -name '*-sources.jar' ! -name '*-javadoc.jar' | sort)
if (( ${#candidates[@]} != 1 )); then
  printf 'Expected exactly one built %s bundle, found %d:\n' "$PATCHED_JDT_UI_BUNDLE" "${#candidates[@]}" >&2
  printf '  %s\n' "${candidates[@]:-<none>}" >&2
  exit 1
fi
BUNDLE_JAR=${candidates[0]}

python3 - "$BUNDLE_JAR" "$OUTPUT_DIR/MANIFEST.MF" <<'PY'
import sys
import zipfile
from pathlib import Path

with zipfile.ZipFile(sys.argv[1]) as archive:
    manifest = archive.read('META-INF/MANIFEST.MF')
Path(sys.argv[2]).write_bytes(manifest)
PY

readarray -t manifest_values < <(python3 - "$OUTPUT_DIR/MANIFEST.MF" <<'PY'
import sys
from pathlib import Path

logical=[]
for line in Path(sys.argv[1]).read_text(encoding='utf-8').splitlines():
    if line.startswith(' ') and logical:
        logical[-1] += line[1:]
    else:
        logical.append(line)
headers={}
for line in logical:
    if ':' in line:
        key, value=line.split(':', 1)
        headers[key.strip()]=value.strip()
print(headers.get('Bundle-SymbolicName', '').split(';', 1)[0])
print(headers.get('Bundle-Version', ''))
PY
)
SYMBOLIC_NAME=${manifest_values[0]:-}
BUNDLE_VERSION=${manifest_values[1]:-}
if [[ "$SYMBOLIC_NAME" != "$PATCHED_JDT_UI_BUNDLE" ]]; then
  echo "Unexpected Bundle-SymbolicName: $SYMBOLIC_NAME" >&2
  exit 1
fi
if ! grep -Fq 'Bundle-SymbolicName: org.eclipse.jdt.ui; singleton:=true' "$OUTPUT_DIR/MANIFEST.MF"; then
  echo 'Built bundle is not the required singleton org.eclipse.jdt.ui replacement' >&2
  exit 1
fi
if [[ "$BUNDLE_VERSION" == *qualifier* || ! "$BUNDLE_VERSION" =~ ^[0-9]+\.[0-9]+\.[0-9]+\..+$ ]]; then
  echo "Bundle-Version was not reproducibly qualified: $BUNDLE_VERSION" >&2
  exit 1
fi
if [[ "$BUNDLE_VERSION" != "$PATCHED_JDT_UI_EXPECTED_BASE_VERSION".* ]]; then
  echo "Built version $BUNDLE_VERSION does not match expected base $PATCHED_JDT_UI_EXPECTED_BASE_VERSION" >&2
  exit 1
fi

javap -classpath "$BUNDLE_JAR" -private org.eclipse.jdt.internal.corext.fix.CleanUpRefactoring \
  | grep -Fq 'EXPAND_CLEAN_UP_SCOPE_METHOD'

DESTINATION="$OUTPUT_DIR/plugins/${PATCHED_JDT_UI_BUNDLE}_${BUNDLE_VERSION}.jar"
cp "$BUNDLE_JAR" "$DESTINATION"
BUNDLE_SHA256=$(sha256sum "$DESTINATION" | awk '{print $1}')
JAVA_VERSION=$(java -version 2>&1 | head -n 1)
MAVEN_VERSION=$("$ROOT_DIR/mvnw" --version | head -n 1)

export OUTPUT_DIR PATCHED_JDT_UI_REPOSITORY PATCHED_JDT_UI_COMMIT PATCHED_JDT_UI_BUNDLE
export SYMBOLIC_NAME BUNDLE_VERSION BUNDLE_SHA256 JAVA_VERSION MAVEN_VERSION
export PRODUCTION_SOURCE SCOPE_TEST ACTUAL_PARENT
export PATCHED_JDT_UI_RELENG_REPOSITORY PATCHED_JDT_UI_RELENG_COMMIT PATCHED_JDT_UI_SDK_REPOSITORY
export PATCHED_JDT_UI_PARENT_SHA256 PATCHED_JDT_UI_PREREQS_SHA256
python3 <<'PY'
import json
import os
from pathlib import Path

bundle = os.environ['PATCHED_JDT_UI_BUNDLE']
version = os.environ['BUNDLE_VERSION']
payload = {
    'schemaVersion': 1,
    'sourceRepository': os.environ['PATCHED_JDT_UI_REPOSITORY'],
    'sourceCommit': os.environ['PATCHED_JDT_UI_COMMIT'],
    'sourceParent': os.environ['ACTUAL_PARENT'],
    'descriptorPatchSha256': os.environ['DESCRIPTOR_PATCH_SHA256'],
    'relengRepository': os.environ['PATCHED_JDT_UI_RELENG_REPOSITORY'],
    'relengCommit': os.environ['PATCHED_JDT_UI_RELENG_COMMIT'],
    'platformParentSha256': os.environ['PATCHED_JDT_UI_PARENT_SHA256'],
    'sdkPrereqsSha256': os.environ['PATCHED_JDT_UI_PREREQS_SHA256'],
    'sdkRepository': os.environ['PATCHED_JDT_UI_SDK_REPOSITORY'],
    'bundleSymbolicName': os.environ['SYMBOLIC_NAME'],
    'bundleVersion': version,
    'bundleFile': f'plugins/{bundle}_{version}.jar',
    'bundleSha256': os.environ['BUNDLE_SHA256'],
    'buildProfile': 'build-individual-bundles',
    'java': os.environ['JAVA_VERSION'],
    'maven': os.environ['MAVEN_VERSION'],
    'scopeExpansionSource': os.environ['PRODUCTION_SOURCE'],
    'scopeExpansionTest': os.environ['SCOPE_TEST'],
}
output = Path(os.environ['OUTPUT_DIR']) / 'provenance.json'
output.write_text(json.dumps(payload, indent=2) + '\n', encoding='utf-8')
PY
python3 -m json.tool "$OUTPUT_DIR/provenance.json" >/dev/null

printf 'Built %s %s from %s\nSHA-256: %s\n' \
  "$SYMBOLIC_NAME" "$BUNDLE_VERSION" "$PATCHED_JDT_UI_COMMIT" "$BUNDLE_SHA256"
