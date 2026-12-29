# JUnit migration capabilities

This matrix describes the executable migration boundary on `main`. It deliberately distinguishes local syntax rewrites from coordinated semantic migrations. A green checkbox means that the listed shape has production code and active tests; it does not mean that every use of the corresponding JUnit feature is migratable.

## Safety model

JUnit migration uses three layers:

1. **Semantic planner** — discovers a closed source scope, resolves bindings, classifies execution semantics and emits stable rejection reasons.
2. **Plan-aware hint program** — performs only planner-authorized local AST rewrites. One declaration selects the plan and implies fail-closed semantic target resolution:

   ```text
   <!requires-plan: contract-id>
   ```

3. **Runtime oracle** — compares JDT JUnit discovery/execution before and after migration where the migration changes test identity or multiplicity.

A missing binding, binary-only participant, stale plan, incomplete project scope or unsupported execution hook prevents the complete migration unit from being produced. Every executable non-plan rule also rejects unknown necessary source API identities and semantic guards using `MATCH` / `NO_MATCH` / `UNKNOWN` diagnostics. Optional compatibility applies only to diagnostic-only hints; `binding-policy: required` also makes those findings strict. Plan-aware hints continue to use only `requires-plan`.

The Java cleanup requires the Jupiter API on the project's current classpath before planning and again before producing a fix. Bundled Jupiter hints require their particular target type. Missing target dependencies retain the source in strict, best-effort and JUnit 6 compatibility modes; recovering a missing JUnit 4 `@Test` remains available when that annotation resolves. An explicit atomic dependency workflow must expose its real selected provider during planning, as the coordinated PDE provider staging does; a migration option alone does not authorize unresolved target references.

## Capability matrix

| Source shape | Status | Execution path | Important boundary |
|---|---:|---|---|
| JUnit 4 lifecycle annotations | Supported | local cleanup / declarative rewrite | mixed or custom lifecycle semantics may require coordinated planning |
| JUnit 4 assertions and assumptions | Supported for classified overloads | local cleanup | message/delta overloads require resolved method/type semantics |
| closed direct assertion/assumption helper | Supported for private and package-private static wrappers | helper declaration plus workspace-wide source caller closure, then ordinary assertion/assumption rewrite | exactly one direct JUnit 4 `Assert`/`Assume` invocation; public/protected, overridable package-instance and compound and recursive boolean helpers use the closed graph contract below |
| static and private instance forwarding helpers for boolean assertions | Supported in strict assertion-only cleanup with Jupiter available | follow a selected call or method reference through resolved static or private instance declarations and search for callers of every method on the path | each forwarder has a statically known target, private or package-private visibility and one call and terminates at a supported fully qualified boolean assertion |
| `@Test(expected=...)` | Supported | imperative body rewrite | wraps the proven method body in `assertThrows` |
| `@Test(timeout=...)` and supported timeout rules | Supported | local structured rewrite | custom timeout wrappers remain unsupported |
| closed recursive or compound boolean assertion/assumption helpers | Supported for one strict cleanup option with Jupiter available | follows resolved static/private calls through sequences and primitive-boolean branches; searches the complete caller closure for every visited helper | requires a proven terminal JUnit boolean check, simple arguments, and accurate workspace search. Missing source, ambiguous dispatch, unsafe message evaluation or an unsupported call blocks expansion. |
| `TemporaryFolder`, `TestName`, supported `ExternalResource` rules | Supported | local or coordinated rule migration | external/binary resource classes require a separately proven contract |
| transitive `ExternalResource` fixture chains | Supported | multi-file semantic plan | every editable fixture and consumer project must be in scope |
| shared source fixture used at both Rule scopes | Supported for independent concrete leaf owners | Retains the fixture fields and class hierarchy. The owner uses Jupiter’s per-method test-instance lifecycle and a separate registration calls the supplier overload of `ExternalResourceExtension.perTest` or `perClass`. | Requires a real compatible support JAR, one public rule field, legally accessible zero-argument virtual hooks, ordinary `apply`, owner-local receiver assignments, and plain JUnit 4 test methods. Multiple methods receive explicit JUnit 4 execution ranks. A selected unfiltered Platform `@Suite` with `@SelectClasses` may still select the owner. Rule peers, TestName, inherited tests/rules, custom runners, opaque rule field or method types, and unproved owners retain their complete Vintage contracts. Strict mode rejects a mixed component without a proven registration. |
| PDE providers for mixed-rule registrations | Consumer and adapter must share the Jupiter callback types | New adapter imports retain the selected support bundle and the consumer’s existing Jupiter API exporter by symbolic name and exact bundle version. Additional Jupiter API packages introduced alongside a registration, such as the one for `@TempDir`, use that same exporter. The planner checks the JDT binary locations and resolves a separate copy of the target with OSGi package-use constraints enabled, preserving the consumer’s existing Platform engine and launcher suppliers. | Existing imports keep their declared ranges. A split consumer API or incompatible adapter prevents automatic registration. |
| staged shared-rule fixtures and inherited-test filtering | Manual support-library integration | `ExternalResourceExtension.perTest` / `perClass` and `InheritedTestsFilter` | Java 21 consumer baseline, explicit dependency and PDE service registration. Manual groups support additional lifecycle contracts when their exact order and hook access have been established. |
| ordinary closed JUnit 3 hierarchy | Supported | `junit3-hierarchy` semantic plan plus plan-aware DSL | constructors, name/result hooks, decorators and custom harness references are rejected |
| simple JUnit 3 `suite()` aggregator | Supported | fail-closed suite model | only plain top-level aggregator types and modeled composition forms |
| JUnit 4 `@RunWith(Suite.class)` / class selection | Supported for modeled forms | suite cleanup | custom runners and dynamic composition require a dedicated contract |
| local JUnit 4 Parameterized provider | Supported for modeled forms | local plugin or coordinated `junit4-parameterized` plan | unsupported provider/runtime shapes remain explicit rejection cases |
| inherited/delegated Parameterized provider | Supported for proven editable source closures | `JUnit4ParameterizedPlanner` plus coordinated `ParameterizedClass` execution | exact source fingerprints, static delegate closure and supported provider rows are required |
| Parameterized constructor/field injection | Supported for proven closed-source plans | ordered semantic relations plus coordinated `ParameterizedClass` execution | stable binding keys, contiguous field indices and proven argument types; unsupported hooks fail closed |
| JUnit 3 custom harness | Not generally supported | dedicated framework migration required | must not be flattened into annotations |
| public/protected helper API or unresolved dispatch | Not yet supported | later #1367 Phase-4 slices | requires stronger dispatch/API/signature proof and complete caller/callee closure |
| newly introduced modeled Jupiter API references in a PDE project | Supported in the explicit headless project-wide runner | changed Java references add required `Import-Package` entries to the existing manifest in the same check/apply transaction | handles imports and qualified references; existing usage alone does not trigger repair, and target provisioning or arbitrary Maven/Gradle dependency changes remain separate |
| project-wide Platform Suite dependency addition | Supported in the headless project-wide check/apply path | a newly imported or fully qualified Platform `@Suite` adds its API package to the PDE manifest, or the `junit-platform-suite` test dependency to a supported standalone Maven module | Maven requires a standard test source path, direct dependencies and an imported JUnit 5.8+ or 6 release BOM for new coordinates. Existing JUnit 4/Vintage dependencies are retained. |
| coordinated PDE Suite deployment | Supported when a newly migrated suite is packaged with explicit Vintage deployment entries | Existing `build.properties` `additional.bundles`, selected feature plug-ins, and selected target IUs receive the Suite API and engine together with the manifest and Java changes | The selected feature owns the test bundle. A selected target has one InstallableUnit planner location for Vintage and pins the Platform launcher to a release, which supplies the two Suite versions. Pinned or filtered Vintage entries fail closed. Legacy engines remain available to other participants. |
| retirement of standalone Maven test-scoped JUnit 4 and Vintage | Supported after migration of a Platform suite selecting source-local Jupiter tests | source and POM share the project-wide check/apply transaction | Only standalone BOM-managed projects with a closed file/dependency inventory and modeled suite members qualify. Additional resource files, generated sources, stale binaries, project references, custom engines, and unknown Java behavior retain the legacy dependencies. |

## Stable rejection categories

The migration reports actionable reason codes rather than applying a partial rewrite. Representative categories include:

- incomplete source hierarchy or references;
- external or read-only project participant;
- excluded JUnit 3 base type;
- custom suite composition, decorator or harness;
- unsupported Parameterized provider or runner shape;
- mixed JUnit generations;
- stale semantic plan or missing planned target;
- missing required semantic binding.

For closed helper discovery, a helper is deliberately not promoted to a coordinated migration seed when it is public/protected, dynamically dispatchable through a package-private instance method, or contains multiple statements. An eligible forwarder contains one call to the next eligible helper. Private instance calls have a fixed dispatch target, so an existing receiver and its arguments can remain in place. Once a helper is accepted, the existing workspace-wide related-source search is authoritative for its caller closure: inaccurate, binary, generated, excluded-root or otherwise non-editable references make the closure incomplete rather than permitting a partial migration.

## Documentation rule

Do not describe the plugin as providing unrestricted “full JUnit 3/4 migration”. The accurate claim is:

> Automated JUnit migration for explicitly modeled local and coordinated source shapes, with fail-closed diagnostics for unsupported execution semantics.

## Executable Parameterized boundary

`JUnit4ParameterizedPlannerTest`, `ParameterizedMigrationDiagnosticsTest` and the coordinated runtime tests exercise the production `junit4-parameterized` planning and execution path. `SemanticRewritePlanFactsTest` checks stable parameter identities in the shared DSL model.

The implementation re-establishes the closed editable scope, compares source fingerprints, re-resolves authorized declarations and uses JDT's JUnit finder/loader adapters to compare ordered test identity, multiplicity, display names and results. The coordinated executor is enabled only when the selected project provides Jupiter's `ParameterizedClass`; unsupported hooks, malformed/ambiguous identities and stale source remain rejection cases. Plans retain stable keys, handles, relations and fingerprints rather than AST nodes.

## Executable helper boundary

`JUnitSharedHelperScopeDetectorTest` covers the first Phase-4 vertical slice:

- caller-selected package-private static assertion helpers are discovered through resolved method bindings;
- a selected private direct wrapper becomes a reverse-reference search seed;
- assertion and assumption options remain independent;
- public, protected and overridable package-private instance helpers are not promoted;
- wrappers with additional behavior are not flattened into the direct-wrapper contract.

`JUnitScopeExpansionTest` covers caller-only selection through a binding-resolved method reference to a static assertion helper in an assertion-only cleanup profile with Jupiter Assertions available. The reference-only path accepts fully qualified `Assert.assertTrue` and `Assert.assertFalse` calls using primitive boolean and string parameters or literals in direct wrappers. Scope expansion adds the helper and its other source callers after the existing workspace search proves same-project closure and each newly admitted source unit passes the assertion checks. The tests cover assertion rewriting, compilation, undo and refusal when a helper or an additional caller contains an assertion whose argument evaluation could change.

The same test class covers selection through several static forwarders, including a private intermediate method and another caller of the terminal assertion wrapper. A separate fixture follows a private instance method on an explicit receiver and rejects the same call when the method is overridable. Both selected calls and method references exercise the compile-and-undo lifecycle. Cycles, unresolved calls, public overloads, and unsafe additional callers leave this scope unexpanded.

Accepted helper methods are passed to the shared `RelatedCompilationUnitSearch`, which performs the workspace-wide source reference closure used by other coordinated cleanups. The ordinary `AssertJUnitPlugin` / `AssumeJUnitPlugin` then owns the actual JUnit invocation and import rewrite once the helper compilation unit is part of the closed cleanup scope.

The parameterized recursive-helper tests also compile the applied change and undo it. They exercise both assertion-only and assumption-only profiles with multiple terminal checks. An unresolved branch withholds the component, and a pure call cycle with no terminal JUnit check never expands the selection.

The same caller search includes editable test roots in referencing projects and parses each unit with its own project classpath. The numeric assertion contract additionally accepts the resolved primitive float/double delta overload of fully qualified JUnit 4 assertEquals. The operands must be side-effect-free reads of the exact overload type or literals, and the delta must be a positive finite literal. Other tolerances and expression evaluation remain outside this expansion.

## Platform Suite resources

`CleanupPatchLifecycleTest` applies the same Java suite migration to a PDE bundle and a standalone Maven test project. Check mode previews both files and restores their bytes. Apply produces the same patch. If a Maven version cannot be derived from the supported BOM, the application rolls back the Java change and reports the reason. `PlatformSuiteDependenciesTest` covers idempotency, CRLF preservation, attributed or inherited Maven model boundaries and annotation detection.

## Roadmap

The detailed implementation roadmap is tracked in #1367. Remaining Phase-4 work includes helpers requiring overload or signature changes outside the proven boolean contract; Phase 5 owns atomic dependency/resource changes. Existing coordinated migration work remains connected to #1217 and #1334.

### Repeated lifecycle methods

`JUNIT4_LIFECYCLE_ORDER_UNPROVEN` retains owners and related test hierarchies when a declaring type has multiple JUnit 4 methods for the same phase (`Before`, `After`, `BeforeClass`, `AfterClass`). The order observed on Vintage may differ on Jupiter. A single hook on each of a parent and child is a different case. Independent classes may still migrate. Inspect the reported phase, combine dependent hooks explicitly and compare the events before retrying. Strict reports now include the explanation and suggested action for retained classes.
