#!/usr/bin/env bash
# SPDX-License-Identifier: EPL-2.0
# Build the local image or test the released CLI on a disposable project.
set -euo pipefail

mode=${1:-check}
case "$mode" in
  build|check|prepare) ;;
  *) echo "Usage: bash $0 [check|prepare|build]" >&2; exit 2 ;;
esac
repo=https://github.com/carstenartur/sandbox
sha=55729e775c58bf67d32bfdcd73fcfb1f24ac7277
raw=https://raw.githubusercontent.com/carstenartur/sandbox/$sha
image=sandbox-cleanup:1.3.12
archive=sandbox-cleanup-cli-1.3.12-dist.tar.gz
work=$(mktemp -d)
trap 'rm -rf -- "$work"' EXIT
cd "$work"
mkdir -p context/dist
fetch() { curl --fail --silent --show-error --location --retry 2 --proto '=https' -o "$2" "$1"; }
fetch "$repo/releases/download/v1.3.12/$archive" "$archive"
fetch "$raw/sandbox_cleanup_docker/Dockerfile" context/Dockerfile
fetch "$raw/sandbox_cleanup_docker/entrypoint.sh" context/entrypoint.sh
sha256sum -c - <<'SUMS'
ba1c2caafe3ae69ce41561388ff360f2c531f57bbd4c3b5bffbccda815387ec9  sandbox-cleanup-cli-1.3.12-dist.tar.gz
e2559f8066c39a1474288a5a08ca4bb9da0d7001ef8df2efcbbf1d514fb0fec8  context/Dockerfile
3b3842240890c24e787bd6e230b3fb3dfb9ad512f3889b78b564fb6625086651  context/entrypoint.sh
SUMS
tar -xzf "$archive" -C context/dist --strip-components=1
test "$(cat context/dist/VERSION)" = '1.3.12'
test -x context/dist/bin/sandbox-cleanup
test -d context/dist/configuration
test -d context/dist/plugins
echo 'Verified Sandbox 1.3.12 build context.'
if [[ $mode == prepare ]]; then exit 0; fi
if [[ $mode == build ]]; then
  docker build --tag "$image" context
  docker image inspect --format '{{.Id}}' "$image"
  docker run --pull=never --rm "$image" --help
  exit 0
fi

# Check the CLI outside Docker, using the review action's default profile.
: "${JAVA_HOME:?Set JAVA_HOME to a JDK 25 installation}"
mkdir -p eclipse/.settings eclipse/src/example
src=src/example/EncodingExample.java
for name in .project .classpath .settings/org.eclipse.jdt.core.prefs "$src"; do
  fetch "$raw/examples/cleanup-review/eclipse/$name" "eclipse/$name"
done
fetch "$raw/.github/actions/cleanup-review/profiles/conservative-encoding.properties" cleanup.properties
sha256sum -c - <<'SUMS'
977b4585e33c7aba57d6fc0d829c47c04247fb857adffe889d3984bf03f39c9e  eclipse/src/example/EncodingExample.java
95ce5c17864c631558da3ab51b0b4f2bb6bdcce594b2c67d019921a5fc4cf502  eclipse/.settings/org.eclipse.jdt.core.prefs
be5cffc9f77f5a6744650bcfcb78beb0f85c7d3502798e7e10cb864d052598ac  eclipse/.project
f241b9d395653e9e99db5a60cd5a7dc7e21cf9d6056450b08145a881de5831e2  eclipse/.classpath
561722411e8d6ba02866dcdcc57aac3317ba482b60468e2aa76545ad51551990  cleanup.properties
SUMS
compile_and_run() {
  "$JAVA_HOME/bin/javac" --release 11 -d "$1" "eclipse/$src"
  output=$("$JAVA_HOME/bin/java" -cp "$1" example.EncodingExample)
  printf '%s %s\n' "$1" "$output"
  test "$output" = '2:1'
}
cp -a eclipse original
compile_and_run before
export SANDBOX_WORKSPACE="$work/workspace"
context/dist/bin/sandbox-cleanup --config "$work/cleanup.properties" \
  --mode apply --scope both --import-project "$work/eclipse" \
  --report "$work/report.json" --source "$work/eclipse/$src"
cat report.json
compile_and_run after
diff -u "original/$src" "eclipse/$src" || test "$?" -eq 1
echo "5574f7176e0297a02a5a24d23de93d9f16defb3d071631e5e6b7c73b49048441  eclipse/$src" | sha256sum -c -
diff -r --exclude='EncodingExample.java' original eclipse
echo 'Source, output and Eclipse metadata verified.'
