# Maven verification cache repair

**Goal:** Reuse the dependencies required by the Maven and Oomph verification jobs without allowing a smaller core build to permanently define their cache contents.

**Evidence:** On main `684800cf`, both the successful core job and the failed Oomph job restored the same 122 MiB `setup-java` dependency cache. Oomph then received Maven Central HTTP 429 while resolving the SDK bootstrap plugins. The successful Codacy job also restored the existing, fuller CodeQL cache. `setup-java` does not save additional dependencies after an exact cache hit.

**Design:** Keep the Maven Wrapper distribution in its own stable cache. Give each Maven verification job a separate dependency cache, keyed by the job, platform and dependency/build configuration. On a miss, reuse the previous cache for that job or the existing CodeQL cache. Maven still resolves declared versions, and the SDK bootstrap still checks every qualified artifact hash.

**Alternatives:** Merely retrying the failed job leaves the cache collision in place. Merely restoring the shared CodeQL cache cannot retain Oomph-specific dependencies. A repository-wide cache framework would add unnecessary scope to this repair.

## Constraints and review focus

- Java 25, the pinned Maven Wrapper and all existing compiler, test and distribution checks remain authoritative.
- Cache reuse must precede SDK provisioning; no build command is skipped on a cache hit.
- Build and Oomph may share a fallback but must save under different keys.
- Maven Wrapper caching must survive POM changes.
- The change does not promise an offline build or suppress failed downloads.

## Work

- [x] Compare the failing Oomph log, successful core/Codacy logs, current workflows and upstream cache implementation.
- [x] Replace the two generic dependency-cache declarations in `.github/workflows/maven.yml` with separate Wrapper and job-specific dependency caches.
- [x] Document the restore order and immutable-cache limitation in `.github/copilot-ref-build.md`.
- [x] Check YAML structure, existing Maven policy tests where locally available, and the exact changed-file scope; obtain independent review.
- [x] Validate the cache restoration, SDK bootstrap and cache saving in the hosted Oomph job.
- [ ] Validate the remaining hosted Maven/JDT contract jobs and integrate through a normal main-based PR.

Configuration validation and real hosted runs supply the evidence for this repair; no new test framework or tests that merely duplicate YAML literals are introduced.

The existing `CiBuildScopeContractTest` is also compiled and run with Java 25 and
`-Xlint:all -Werror`. Its copyright header was incorrectly parsed as unattached
Javadoc by that compiler; changing it to an ordinary block comment removes the
warning without weakening any compiler option or changing test behavior.

Independent review identified the SDK qualification receipt and bootstrap Java
source as additional dependency selectors. Both are included in the primary
cache key, together with Maven configuration, so a new SDK pin or an updated
bootstrap plugin version can populate a fresh cache. The CodeQL fallback keys
remain byte-for-byte compatible with their existing producer.

The first hosted Oomph verification succeeded on `c320ac14`: it restored the
CodeQL fallback, ran the SDK and fresh/update workspace checks, and saved its
own dependency and Wrapper caches (job `141639173997`). The same PR exposed the
same incomplete-cache failure in the pinned JDT contract job `141638858570`:
Tycho's target-platform-validation plugin was missing, and Maven retained the
earlier Central HTTP 429 failure. Apply the same cache policy to that contract
job, retaining its existing commands and checks.

The next revision exposed the same failure in quality job `141644075513`, which
could not resolve the bootstrap exec/surefire plugins, and patched JDT preview
job `141644063164`, whose CodeQL seed lacked the upstream Tycho 5.0.0 extension.
Give these jobs the same independent-cache policy. Keep the quality schedule
gate on both new steps. The patched preview key also covers its upstream pins
and build script; a successful native preview can now retain dependencies that
the CodeQL build never uses. Its previous restore-only fallback could not save
those additions after the generic setup-java cache's exact hit.

Independent review identified the upstream `.env` pins, generated-reactor XML
and repository publisher script as further dependency selectors; all three are
included. The stock-target compatibility comparison intentionally keeps its
separate temporary Maven repository and may still need network downloads.
