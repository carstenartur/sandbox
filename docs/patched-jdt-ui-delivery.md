# Patched JDT UI delivery

## Purpose

The normal Sandbox target and product use the stock Eclipse 2026-12 / Platform 4.42 JDT UI bundle. Automatic multi-file cleanup scope expansion is an optional product capability that requires a reviewed replacement of the singleton `org.eclipse.jdt.ui` bundle.

This delivery path is separate from the ordinary update site. It proves source provenance, target compatibility, exact p2 publication, installation into the materialized Linux product, product startup, and a real preview/apply/undo cleanup lifecycle before any public patch channel is considered.

## Immutable 4.42 source coordinates

`.github/patched-jdt-ui.env` pins:

- repository: `https://github.com/carstenartur/eclipse.jdt.ui.git`;
- commit: `a8e3cdd24b17530058a0c3785412c5f1023b6a22`;
- parent commit: `8494eae205031a837f182340942b7bdf1367ec51`;
- bundle: `org.eclipse.jdt.ui`;
- expected base version: `3.40.0`;
- target JDT feature: `org.eclipse.jdt` version `3.20.800.v20261125-2300`.

The commit has the official Eclipse 4.42/JDT UI release commit as its sole parent. The build verifies this parent directly from the immutable Git commit object, including in the depth-one checkout, and records the verified `sourceParent` in `provenance.json`.

The build also pins the matching releng release commit `390701ac18f24f89c1348d7aab356b24e0ebaa14` from `eclipse-platform/eclipse.platform.releng.aggregator`. Its JDT UI gitlink is the expected source parent above. The unmodified `eclipse-platform-parent` POM and `eclipse-sdk-prereqs` target are SHA-256 checked and included in a small local reactor with JDT UI. This keeps the build independent of Maven snapshot retention. The SDK repository is the exact `R-4.42-202611252300` release. Provenance records the releng repository, commit, both descriptor hashes and SDK repository.

Eclipse 4.42 generates module descriptor edits during Organize Imports. The port retains that release behavior, including edit merging and save modes, and records the source files that require each generated descriptor edit. It extends affected previews with the descriptor and all contributing source files before grouping them. A shared descriptor connects its dependent candidates into one selection and Undo unit; unrelated imports remain independently selectable. Native regressions exercise source-only previews, shared descriptors, independent imports, preserved descriptor edits, and apply/undo.

The retained patch includes scope expansion and coordinated-preview support. The synchronization manifest preserves the fork-specific files. Before compilation, the build checks the scope-expansion source and test against that manifest:

- `CleanUpRefactoring.java`;
- `MultiFileCleanUpScopeExpansionTest.java`;
- `.github/fork-specific-files.txt`.

The runtime baseline must not be confused with the historical R4_40 source corpus used by the before/after migration tests. That corpus retains its original commit and provenance.

## Local stages

### 1. Build the pinned replacement bundle

```bash
xvfb-run --auto-servernum bash .github/scripts/build_patched_jdt_ui.sh target/patched-jdt-ui
```

The script checks out only the immutable commit, verifies its sole parent, productive source, PDE tests and synchronization manifest, and builds the replacement with its native regression test bundle in the same release reactor. The single Maven `clean verify` invocation selects `ImportOrganizeTest25`, `CoordinatedCleanUpPreviewTest`, and `MultiFileCleanUpScopeExpansionTest`, explicitly enables tests, and fails if no tests execute. The existing pinned SDK repository supplies the platform test harness, text tests, and performance test bundle; JDT test dependencies come from the same source reactor.

Before a replacement bundle can be published, the Java report verifier requires all three classes, zero failures/errors/skips, and execution of each new module-descriptor regression. It checks actual testcase entries as well as suite counts. Raw native XML reports and the successful summary are retained under `test-results/`; failed Maven runs retain any available reports and Workbench log. Both existing CI workflows run this same script under Xvfb and upload the evidence, so a failed or absent native test blocks their downstream compatibility, p2, and runtime checks. Local reproduction uses the identical script and Maven selection shown above.

After the native gate passes, the script validates singleton identity and the `3.40.0.*` version and writes SHA-256 provenance.

### 2. Compare against the resolved Sandbox target

```bash
bash .github/scripts/compare_patched_jdt_ui_with_target.sh \
  target/patched-jdt-ui \
  target/patched-jdt-ui-compatibility
```

The gate resolves the checked-in Eclipse 2026-12 target and compares execution environment, required bundles, imports, exports, versions and checksums. A difference is rejected rather than assumed compatible.

### 3. Publish an exact-version p2 repository

```bash
bash .github/scripts/publish_patched_jdt_ui_repository.sh \
  target/patched-jdt-ui \
  target/patched-jdt-ui-compatibility \
  target/patched-jdt-ui-p2
```

The repository contains the replacement bundle and a carrier feature that pins its exact version. Repository metadata, artifact identity, sizes and SHA-256 values are verified.

### 4. Build, patch and start the product

```bash
mvn -Pproduct -T 1C --batch-mode clean package -DskipTests
bash .github/scripts/smoke_test_patched_jdt_ui_repository.sh \
  target/patched-jdt-ui-p2 \
  target/patched-jdt-ui-installation
```

The normal stock product is built first. The p2 director then installs the exact patch feature, verifies the active simpleconfigurator entry and installed bytes, and starts the modified product.

### 5. Execute the real cleanup lifecycle probe

```bash
bash .github/scripts/run_patched_jdt_ui_scope_probe.sh \
  target/patched-jdt-ui-p2 \
  target/patched-jdt-ui-installation \
  target/patched-jdt-ui-runtime-probe
```

The wrapper first proves that the supplied p2 repository and installation evidence name the same feature and the same bundle ID, version and SHA-256. The installed Equinox application then creates two Java compilation units while initially selecting only one. The cleanup's optional `expandCleanUpScope(...)` method discovers the second unit. The probe requires fixed-point expansion, complete preconditions, two previews, atomic apply, a non-null undo change and byte-exact restoration.

## CI evidence

`.github/workflows/patched-jdt-ui-bundle.yml` runs when this delivery surface changes. Each stage consumes the previous stage's immutable artifact and uploads bounded evidence. The stock target and ordinary Sandbox update site remain independent of the optional patch.

## Claim boundary

A green workflow proves the Linux GTK x86_64 product path with Java 25 and the checked-in Eclipse 2026-12 target. It does not claim Windows or macOS runtime execution and does not automatically publish a persistent public patch repository.
