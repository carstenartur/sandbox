# Reviewing the Sandbox modernization examples

The examples start from [ba2ad41](https://github.com/carstenartur/sandbox/commit/ba2ad41c798e56de3af87a46a88260cb5c5e5fdd).
The links below pin the code behind the observations on 29 December 2026.
The local runs used Linux x86_64 and Java 25.0.5. Treat the development
changes separately from what ships in Sandbox 1.3.12.

| Step | What to inspect | Local observation or limit |
| ---: | --- | --- |
| 1 | [Six regression cases](https://github.com/carstenartur/sandbox/tree/6029452409e2ae835ab28f6f6c3bbc3525773b96/qa/migration-cases) | Nine invocations pass on both the original and the handwritten reference. |
| 2 | [Compare JUnit XML](https://github.com/carstenartur/sandbox/tree/cb56c7c18e098b3b082592b3591b86ac8ee96839/qa/migration-verifier) | The Java verifier checks identity, multiplicity and status. Review the four parameter name changes separately. |
| 3 | [Check a selected package](https://github.com/carstenartur/sandbox/blob/bb1ce4308415d60b5f4fae1786ab3830f398a4ea/qa/tool-comparison/sandbox/batch.json) | One control migrated by ID and receipt. Nine tests passed. The verifier suite for steps 2 and 3 passed all 23 tests. |
| 4 | [Inspect a CHECK report](https://github.com/carstenartur/sandbox/tree/95df9e4f28ea99a3c97e6193862e5cddcba4e2d0/sandbox_junit_cleanup) | Three model tests and a local SWT widget check. Select a package and copy its arguments. The view does not run cleanup. |
| 5 | [Review the lifecycle safeguard](https://github.com/carstenartur/sandbox/blob/95df9e4f28ea99a3c97e6193862e5cddcba4e2d0/sandbox_junit_cleanup/MIGRATION_CAPABILITIES.md) | The release failed one of nine invocations. With the local change six passed on Jupiter and three on Vintage. |
| 6 | [Two small JDT UI packages](https://github.com/carstenartur/sandbox/tree/bb1ce4308415d60b5f4fae1786ab3830f398a4ea/qa/jdt-ui-small-batches) | The original, each patch alone and the combined patch ran the same 106 methods on the classpath. |
| 7 | [Compare the tools](https://github.com/carstenartur/sandbox/tree/bb1ce4308415d60b5f4fae1786ab3830f398a4ea/qa/tool-comparison) | Sandbox and OpenRewrite were executed. IntelliJ IDEA and NetBeans have instructions only. |
| 8 | [Landing page source](../../.github/pages/index.html) | The example switches between missing and restored cases using keyboard or pointer. Local browser check only. |
| 9 | [Quickstart](../../README.md#quickstart) and [Marketplace copy](../marketplace.md) | Review the wording against the installed version before publication. |
| 10 | [Discovery](../articles/junit-test-inventory.md), [rule authoring](../articles/project-rule-utf8.md) and [arithmetic](../articles/verified-java-arithmetic.md) | The three runnable examples check method discovery, exact UTF-8 previews and integer factoring. |
| 11 | [Tycho cleanup](https://github.com/carstenartur/sandbox/tree/8a47bbf57d2724b9ef60a45c219bee24d770228c/qa/tycho-cleancode) | Two real Maven goal runs and two registry passes. Each second pass left the Java source unchanged. |
| 12 | [Review a mined rule](https://github.com/carstenartur/sandbox/tree/3c197d05a0949b1bdf72d4d3e8348fcc94a826e4/qa/mined-rule-verification) | Thirteen tests. The sample is synthetic. The review does not install rules or change approval status. |

The Eclipse model and widget checks do not replace the complete PDE regression
suite. Run the normal project checks on the intended integration revision
before release. The current [pinned Workbench tests](../../qa/upstream-jdt/README.md#headless-and-interactive-evidence-are-distinct)
cover separate, previously recorded scenarios.
