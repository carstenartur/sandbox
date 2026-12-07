# Sandbox Headless Cleanup Application

> **Navigation:** [Main README](../README.md) · [Installed Help](../sandbox_cleanup_application_help/html/index.html)

Runs the cleanup implementations installed in an Eclipse/Equinox distribution without opening the workbench.

For command-line use on Linux x86_64, download the `sandbox-cleanup-cli` ZIP or tarball from [GitHub Releases](https://github.com/carstenartur/sandbox/releases) and run `bin/sandbox-cleanup`. Both archives contain the application bundle, Eclipse runtime, and launcher. Maven builds can use [`io.github.carstenartur:sandbox-maven-plugin`](../docs/maven-plugin.md), which downloads the matching distribution on first use.

## Application ID

```text
org.sandbox.jdt.core.JavaCleanup
```

This is the default, per-compilation-unit application. The separate
[project-wide QA runner](#project-wide-migration-qa) has its own option set and
passes complete project scope to one cleanup refactoring.

## Recommended first run

Use a disposable workspace and check mode before allowing writes:

```bash
eclipse -nosplash \
  -data /tmp/sandbox-cleanup-workspace \
  -application org.sandbox.jdt.core.JavaCleanup \
  --import-project "$PWD" \
  --mode check \
  --scope both \
  --config "$PWD/cleanup.properties" \
  --report /tmp/sandbox-cleanup-report.json \
  "$PWD"
```

`--import-project` requires an Eclipse `.project` file. Cleanup inputs must map to files inside the selected workspace after import.

## Exit-code contract

| Code | Meaning |
|---:|---|
| `0` | Help; successful apply; or check/diff found no required changes |
| `1` | Invocation, configuration, workspace/import, processing, refactoring, patch, or report error |
| `2` | Check/diff found required changes and no error occurred |

**Error `1` takes precedence over change result `2`.** A partial failure is never reported merely as “cleanup required.” Diagnostics remain on stderr under `--quiet`.

## Modes

- `--mode apply` writes cleanup changes. This is the default.
- `--mode check` applies the refactoring in the running workspace only long enough to detect changes, restores the original source bytes, and returns `2` when changes are required.
- `--mode diff` has the same restoration and exit behavior and prints a simple unified diff unless `--quiet` is active.

## Arguments

| Option | Contract |
|---|---|
| `-config`, `--config <file>` | Required Java properties file with Eclipse cleanup option keys |
| `--import-project <dir>` | Imports one checked-out Eclipse project into the selected workspace |
| `--source <path>` | Adds a source file or directory; positional paths are also accepted |
| `--scope main\|test\|both` | Selects conventional source sets (`src/test`, `src/tests`, or explicit `test`/`tests` roots); default `both` |
| `--patch <file>` | Writes collected diff output for changed files |
| `--report <file>` | Writes JSON execution evidence |
| `-quiet`, `--quiet` | Suppresses progress/diff output, not errors |
| `-verbose`, `--verbose` | Prints each processed file and output artifact |
| `-help`, `--help` | Prints built-in usage and exits `0` |

`--quiet` and `--verbose` are mutually exclusive.

### Scope behavior

For `main` and `test`, the public application wrapper expands directory roots into a deterministic sorted list of concrete Java files before cleanup begins. When an Eclipse `.project` ancestor is available, classification is relative to that project root; unrelated workspace ancestors and Java package names therefore cannot change the source set.

- `main`: `src/main` and Java paths without a conventional test-source marker;
- `test`: `src/test`, `src/tests`, top-level project `test`/`tests` directories, and explicit roots named `test`/`tests`;
- `both`: caller inputs are left unchanged.

A valid scoped directory with no matching Java files is a successful zero-file run.

## Cleanup configuration

The configuration is a standard Java properties file. Keys are interpreted by the cleanup implementations installed in the running Eclipse distribution.

```properties
cleanup.format_source_code=true
cleanup.organize_imports=true
cleanup.remove_unused_imports=true
cleanup.add_missing_override_annotations=true
```

Do not assume every key is available in every target platform. Keep the target and installed Sandbox features reproducible.

## Output and evidence

A successful check run with two required changes writes progress similar to:

```text
Using configuration file: /work/cleanup.properties
Starting cleanup...
Mode: check
Cleanup done.
Files changed: 2
```

An invalid source mapping is written to stderr and produces exit `1`:

```text
Skipping file outside workspace: /work/other/Outside.java
```

The JSON report contains:

- tool/version, mode, and scope;
- start/end time and duration;
- processed and changed-file counts;
- changed paths;
- `errorCount` and collected `errors`.

If the report itself cannot be written, the process exits `1`; that failure naturally cannot be stored inside the missing report.

## CI integration

Handle `2` separately from execution errors:

```bash
set +e
eclipse -nosplash \
  -data "$RUNNER_TEMP/sandbox-cleanup-workspace" \
  -application org.sandbox.jdt.core.JavaCleanup \
  --import-project "$PWD" \
  --mode check \
  --config "$PWD/cleanup.properties" \
  --report "$RUNNER_TEMP/sandbox-cleanup-report.json" \
  "$PWD"
status=$?
set -e

case "$status" in
  0) echo "Cleanup check passed" ;;
  2) echo "Cleanup changes are required" >&2; exit 2 ;;
  *) echo "Cleanup execution failed" >&2; exit "$status" ;;
esac
```

Archive the JSON report and stderr when diagnosing CI failures.

## Safety and limitations

- When handing a headless workspace to another Eclipse process, add `--launcher.appendVmargs` before `-application` and append `-vmargs -Dsandbox.cleanup.awaitWorkspaceJobs=true` after the source paths. The cleanup application then waits for JDT indexing, automatic builds and active PDE classpath updates before releasing the workspace.
- Keep source under version control and start with `check` or `diff`.
- A file outside the workspace is an error, not a successful skip.
- Cleanup behavior depends on resolved Eclipse projects, classpaths, bindings, and installed cleanup bundles.
- The scope filter recognizes conventional `src/test`, `src/tests`, and explicit `test`/`tests` roots; use explicit roots with `both` for custom source sets.
- The generated diff is review evidence, not a rename- or binary-aware replacement for Git diff.
- Patch/report write failures and source restoration failures produce exit `1`.

## Project-wide migration QA

The separately registered application `org.sandbox.jdt.core.ProjectWideJavaCleanup`
exists for semantic migration QA. It collects all source compilation units from
one Eclipse Java project and adds them to one `CleanUpRefactoring`, so supported
coordinated migrations can see their complete source scope.

For example, on headless Linux (the entry point creates an SWT display):

```bash
xvfb-run --auto-servernum eclipse -nosplash \
  -data /tmp/sandbox-project-cleanup-workspace \
  -application org.sandbox.jdt.core.ProjectWideJavaCleanup \
  --project my-eclipse-project \
  --project-location "$PWD" \
  --mode check \
  --config "$PWD/cleanup.properties" \
  --report /tmp/sandbox-project-cleanup.json \
  --patch /tmp/sandbox-project-cleanup.patch
```

Use the name declared by the project's `.project` file for `--project`.
`--project-location` imports that existing Eclipse project when needed; it can
be omitted for a project already imported into the selected workspace.
The classpath and dependencies must resolve in that runtime.

This runner requires `--project`, `--config` and `--report`. Its modes are
`check` (the default) and `apply`; the per-file runner's `diff`, `--scope`
and positional-input options do not apply. In the default whole-project mode,
check temporarily performs the change, captures the changed bytes and restores
tracked source and project-resource bytes before writing the patch/report. An incomplete change execution attempts
to restore those snapshots.
Exit codes are `0` for success, `2` for changes required in check mode and
`1` for errors, with errors taking precedence.

### Reviewing a JUnit migration in batches

Add `--batch-max-files 20` to the project-wide check command above to preview
review packages of up to 20 changed Java compilation units each. Analysis
still sees the complete project and uses the cleanup's configured planning
limits. The batch check uses JDT’s native source preview to plan the related
descriptor edits. The JSON `batches` array lists each package's source files,
required project resources, stable ID and review receipt. An atomic component can exceed the requested
limit. Its entry identifies the files and dependencies that keep it together.
The planner groups edits using the cleanup’s coordinated candidates and JDT bindings
in the original and proposed sources. For example, moving a declaration can affect
an unchanged caller. Run the project build and test suite after applying each batch.
If retiring Maven Vintage dependencies needs all original suite and member
transitions in one proof, those source files and the POM share one package.

To apply a package, use the same project, configuration and file limit, and
add the ID and receipt from its report.

```bash
  --mode apply --batch-max-files 20 --batch "$id" --batch-receipt "$receipt"
```

The application plans the full project again before executing the selected
package. The receipt covers the reviewed project sources, descriptors, classpath,
compiler settings and cleanup configuration. A stale receipt fails before execution.
Run check after each package to review the remaining work,
including any transitions that become available after a compatibility bridge.
Descriptor changes required for that package join the same LTK Undo operation.
The file limit and package selection are project-application options. The
Workbench cleanup wizard retains its existing candidate selection.

For a JUnit Platform suite migration in a PDE test bundle, pass
`--pde-deployment /FeatureProject/feature.xml` and
`--pde-deployment /TargetProject/tests.target` to include the deployment
descriptors in the same transaction. Both paths identify workspace files.
The feature must directly package the selected bundle. The target must identify
one planner location with an unfiltered Vintage unit, one repository and a fixed
JUnit Platform launcher release (1.x or 6.x). The new target units use the same
version as that launcher. The
feature and target use the existing unpinned Vintage entry as the source for
additional Suite API and engine entries. Existing Vintage units remain available
to other tests. A bundle's existing `additional.bundles` entry in
`build.properties` is augmented when it already lists Vintage.

To verify the deployed suite independently, run the normal Tycho
`CleanupPatchLifecycleTest` with `SANDBOX_PDE_SUITE_REPLAY` pointing to a new
empty directory. From the Sandbox checkout run the independent JUnit replay:
```sh
./mvnw -f qa/pde-suite/verify.xml -Dpde.capture=/absolute/path/to/capture verify
```
The replay needs Java 21+ and uses Tycho 5.0.4. Set
`-Dpde.repository=file:///path/to/p2` to use a local mirror for the captured
target. To supply Maven settings or a local repository to both nested Tycho
builds, set `MAVEN_ARGS` before running the replay (for example,
`MAVEN_ARGS="-s /absolute/path/to/settings.xml -Dmaven.repo.local=/absolute/path/to/cache"`).
The two reactors compile the exported Java source and manifests with warnings
as errors, package the feature, launch `AllTests` on each engine, and check
that each launch executes exactly `probe.ExampleTest#adds` successfully.

A patch spanning sibling projects uses paths relative to the common containing
directory. Apply that patch from this directory. A single-project patch remains
relative to the selected bundle. If a selected descriptor cannot be interpreted,
the application restores every changed participant.

Review the complete patch, planning diagnostics and the project's normal tests.
The project-wide runner also adds `Import-Package` entries to an existing PDE
manifest for modeled Jupiter API packages newly referenced by changed Java
sources. This includes ordinary and static imports, wildcard imports and fully
qualified references, such as extension, parallel and parameter-provider APIs.
Existing Jupiter references alone do not trigger descriptor repair; comments,
strings and unrelated packages are ignored. The manifest joins the same
check/apply transaction as the Java changes.

These PDE imports do not install the required bundles into a target or add
arbitrary Maven/Gradle dependencies. The separately documented Platform Suite
dependency and deployment paths retain their own applicability contracts.
Project scope does not broaden the [supported migration shapes](../sandbox_junit_cleanup/MIGRATION_CAPABILITIES.md).
The default CLI and
cleanup-review action continue to use the per-compilation-unit application.
See the [upstream JDT QA workflow](../qa/upstream-jdt/README.md) for reproducible
before/after evidence recipes.

## Implementation structure

- `ScopeFilteringCodeCleanupApplicationWrapper` is the registered Equinox entry point and resolves scoped roots.
- `CodeCleanupApplicationWrapper` validates/imports the workspace project and maps collected errors to process exit `1`.
- `CodeCleanupApplication` parses cleanup arguments, executes refactorings, restores dry-run sources, and produces patch/JSON evidence.

## Verification

```bash
xvfb-run --auto-servernum mvn --no-transfer-progress \
  -pl sandbox_cleanup_application_test -am verify
```

Regression tests cover the public exit-code path, quiet-mode errors, project-import argument failures, and main/test/both scope expansion.

## License

Eclipse Public License 2.0, with the secondary-license terms declared in the source headers.
