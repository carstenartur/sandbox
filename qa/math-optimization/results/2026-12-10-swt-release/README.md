# Eclipse 4.42 SWT qualification

The active CI cohort uses the official [4.42 release repository](https://download.eclipse.org/eclipse/updates/4.42/R-4.42-202611252300/).
The previous integration-build archives returned HTTP 404. This is a new, explicit
cohort; the historical November source and result records remain unchanged.

| Input | Exact identity |
| --- | --- |
| SWT `R4_42` peeled commit | `16080ee4c2ef7af8d1bb9369a2e0e8062b5145d0` |
| Platform aggregator `R4_42` peeled commit | `390701ac18f24f89c1348d7aab356b24e0ebaa14` |
| SWT archive version | `3.136.0.v20261118-0924` |
| GTK x86-64 binary SHA-256 | `a73f7cad59709a06e86fe2f3352a341fd7199e7d2f76848c9629999389fb61c9` |
| Source archive SHA-256 | `5fd0cf0ade225d3bf8833d221c38fb7a63b9e6c13c84f9f542aab00a797ba065` |

The platform gitlink and binary `Eclipse-SourceReferences` identify the same SWT
commit. JGit checks the exact tag/commit and compares all six complete source
classes plus `SWT.java` byte-for-byte with the source archive. A local mirror is
optional; it must retain the canonical origin and the exact commit check.

This release already contains the factored JPEG indices and simplified renderer
scroll expression. The active gate requires their canonical ASTs and zero extra
whole-file edits, while retaining the actual JPEG and native renderer execution
and wrong-result mutants. It must still produce a PNG refinement, a TIFF
refinement and the selected ImageData bit-index refinement, compile every
original/generated class, preserve Apply/Undo and reject stale dependencies.
Historical positive renderer and generic branch regression tests remain separate.

The local Java 25 qualification passed 13 tests with one conditional upstream
inventory test skipped; its compressed Maven log is retained here. The selected
JPEG extraction/storage probes execute 300 cases each and TIFF executes 112;
each detects its deliberately wrong arithmetic mutant. This local run does not
claim execution of the native renderer or complete upstream GTK suites.

CI runs those native checks and both complete upstream modules on the matching
release build inputs. The generated run is offline. Every test report must carry
dependency coordinates; identical per-report coordinates and actual JAR-byte
receipts are required between phases. The historical `record`/`inventory`
commands still require their original 175-report, 5,012-test identity. The new
`cohort` command never relabels a release run as that historical result.
