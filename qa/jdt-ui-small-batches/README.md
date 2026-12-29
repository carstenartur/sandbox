# Two small Eclipse JDT UI migrations

A reviewer can take either patch first. Sandbox checked three classes at
[eclipse.jdt.ui d28b6598](https://github.com/eclipse-jdt/eclipse.jdt.ui/tree/d28b6598b8effd1fe0f7119191b5c26112dc1da2)
with [test and assertion conversion](profile.properties), best effort off and
`--batch-max-files 2`. Both dependency lists were empty. The full check and
apply patches were byte-identical. The two patches here contain the same edits
with zero context for the isolated source tree. No hand edits to the output.

| Sources changed | Jupiter | Vintage | Successful |
| --- | ---: | ---: | ---: |
| None | 0 | 106 | 106 |
| HierarchicalASTVisitorTest + JavaCodeTokenizerTest | 98 | 8 | 106 |
| RenamingNameSuggestorTests | 8 | 98 | 106 |
| Both packages | 106 | 0 | 106 |

## Replay without touching the JDT checkout

Set `JDT` to the absolute path of a clean LF checkout at the pinned revision
and `CLI` to the extracted Sandbox 1.3.12 CLI directory containing `plugins`.
Use JDK 25. From the Sandbox root run the following in Bash.

```bash
set -eu
qa="$PWD/qa/jdt-ui-small-batches"
test "$(git -C "$JDT" rev-parse HEAD)" = d28b6598b8effd1fe0f7119191b5c26112dc1da2
stage=$(mktemp -d)
p=org/eclipse/jdt/ui/tests
for f in core/HierarchicalASTVisitorTest hover/JavaCodeTokenizerTest; do
  mkdir -p "$stage/src/$p/${f%/*}"
  cp "$JDT/org.eclipse.jdt.ui.tests/ui/$p/$f.java" "$stage/src/$p/$f.java"
done
mkdir -p "$stage/src/$p/refactoring"
cp "$JDT/org.eclipse.jdt.ui.tests.refactoring/test cases/$p/refactoring/RenamingNameSuggestorTests.java" "$stage/src/$p/refactoring/"
(cd "$stage" && git apply --unidiff-zero "$qa/core-hover.patch" "$qa/rename.patch")
mvn -f "$qa/pom.xml" -Dsource.root="$JDT" -Dcandidate.root="$stage/src" -Dcli.home="$CLI" test
```

The single outer test pins all six original files by SHA-256. It compiles
the three product classes alongside the tests for every run, loads them in
a fresh classloader and compares method identities, status, expected engines
and `-Xlint:all` diagnostics. Inspect `target/*-tests.tsv` and
`target/*-diagnostics.txt`. Omit `candidate.root` to check inputs alone.

## Scope of the observation on 29 December 2026

The replay used Java 25.0.5 and JUnit Platform 6.1.3. All four runs retained
the same six existing unattached header comment warnings. No skips or aborts.
The transformation used the 1.3.12 CLI with the
[lifecycle safeguard](https://github.com/carstenartur/sandbox/commit/95df9e4f28ea99a3c97e6193862e5cddcba4e2d0)
and a reduced classpath for indexing. Include the pinned tokenizer API when
regenerating. Using a different SDK tokenizer left one message-first
`assertTrue` unresolved and the resulting candidate failed compilation.

This is a classpath test of the selected sources. It does not exercise the
OSGi test application, suite discovery in the entire IDE, or the upstream
build. The [full pilot](../upstream-jdt/README.md) has different gates.
