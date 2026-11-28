# Target Platform

> **Navigation**: [Main README](../README.md) | [Architecture](ARCHITECTURE.md) | [Roadmap](TODO.md)

`sandbox_target` is the PDE target-definition module used by Tycho and by Eclipse developers working on Sandbox. It defines the APIs and installable units against which every Eclipse plug-in module is compiled and tested.

## Current baseline

| Component | Value |
|---|---|
| Eclipse simultaneous release | Eclipse 2026-09 |
| Eclipse Platform | 4.41 |
| Java execution environment | Java 25 |
| Tycho | 5.0.4, from the root `pom.xml` |
| Orbit aggregation | 2026-09 |
| Bouncy Castle | 1.87 from Orbit maven-osgi release 4.42.0 |

This is a named, pinned release line rather than a floating `latest` Eclipse repository. Installable units with version `0.0.0` select the newest matching IU currently published inside those named repositories, so a completely immutable build would additionally require a mirrored or qualifier-pinned repository snapshot.

The active Sandbox target is Eclipse 2026-09. Compatibility must be established by the exact-revision automated gates, not by this version declaration alone. Compatibility with older Eclipse releases is not claimed by the current automated gates.

## Authoritative files

- `eclipse.target` — PDE/Tycho target definition.
- `pom.xml` — target-definition Maven artifact.
- root `pom.xml` — Tycho, Java, and the reference to the target artifact.
- `../docs/capabilities.json` — machine-readable public baseline.

`RepositoryBaselineConsistencyTest` verifies that the target, root build, product, p2 category, Oomph setup, capability inventory, and active documentation describe the same Eclipse release.

## Repositories and installable units

The target currently resolves:

1. Eclipse 2026-09 SDK, JDT, PDE, executable, AST View, Java Element View, PDE spies, EMF Common/Ecore, and the p2 user interface features;
2. the matching Orbit 2026-09 aggregation for Apache Commons and Gson bundles;
3. the Eclipse license feature;
4. EGit and JGit;
5. the four Bouncy Castle bundles (`bcutil`, `bcprov`, `bcpkix`, `bcpg`) at 1.87.0 from the Orbit maven-osgi 4.42.0 release;
6. SWTBot for real-workbench UI tests.

The exact list is declared in `eclipse.target`; this README is explanatory and must not be treated as a substitute for that file.

Gson is explicitly included for the OSGi runtime of `sandbox_common_core`. Its Maven dependency makes compilation work,
but a PDE development launch also needs the compatible Gson bundle in the active target.

The root POM deliberately does not repeat these repositories as global p2 repositories. Tycho combines POM repositories
with the target's selected units; repeating a repository exposes its complete contents in addition to the target closure.
Keep build dependencies in the target. The product alone declares the pinned JustJ repository for JRE assembly and
materialization. Babel remains a repository reference offered by the product, without becoming a build dependency.

The update site publishes references from these IU target locations with `addIUTargetRepositoryReferences`. Together with
`filterProvided`, this keeps externally provided dependencies out of the assembled Sandbox update site while retaining
their installation sources. EMF Common/Ecore and the p2 user UI are explicit target roots because product feature groups
and the inherited p2 UI extra requirement need them even after the global repositories are removed.

The target-definition module has no bytecode. Its POM unbinds the inherited SpotBugs `analyze-compile` execution with
`phase=none`. A SpotBugs skip property is insufficient here: Maven can resolve the goal's test dependencies before the
goal checks whether it has files to analyze. The normal target validation and packaging executions still run.

## Building with the target

From the repository root:

```bash
mvn -T 1C clean verify
```

Tycho builds `sandbox_target` first and resolves all dependent plug-in modules against it. To exercise product and p2 packaging as well:

```bash
mvn -Pdistribution clean verify
```

The distribution build is intentionally sequential.

## Using the target in Eclipse

1. Open `sandbox_target/eclipse.target` in the PDE Target Definition editor.
2. Let PDE resolve all repositories and installable units.
3. Select **Set as Active Target Platform**.
4. Check the Problems view before importing or editing plug-in projects.

The official Oomph project provisions the development tools and activates this target after importing the projects.
IDE provisioning and workspace target resolution remain separate operations.

## Updating the baseline

Treat an Eclipse baseline update as one coordinated transaction:

1. update `eclipse.target`, including matching Orbit and Bouncy Castle sources;
2. update root `pom.xml` API version pins and any product-only repository pins;
3. update `sandbox_product/sandbox.product` and `sandbox_product/category.xml`;
4. update the contributor Oomph setup and its real-SDK acceptance test;
5. update `docs/capabilities.json` and regenerate `docs/capabilities.md`;
6. update active build, contribution, target, product, and Oomph documentation;
7. run Maven, capability, distribution, Help/SWTBot, and security gates.

Do not rewrite dated QA records to make an earlier review appear to have used the new baseline. The frozen JDT migration corpus in `qa/upstream-jdt/pins.env` and its dedicated Oomph QA configuration retain R4_40 independently of the active contributor/runtime target. Changing that corpus requires a separate, coordinated evidence update.

## Troubleshooting

### Target does not resolve

Verify the named release and Orbit URLs, then clear only the relevant local p2/Tycho cache if a corrupt download is proven. Do not solve a resolution conflict by silently switching one file to a different Eclipse release.

### Bundle version conflict

Check all four Bouncy Castle versions in the root Maven dependency management, the Tycho extra requirements and the PDE target. Maven uses 1.87 and the corresponding Orbit installable units use 1.87.0. When updating, confirm the pinned Orbit repository supplies all four units and the Eclipse consumers accept their exported package versions.

### IDE and Maven disagree

Confirm that `eclipse.target` is the active PDE target and that Maven runs with Java 25. The active IDE installation alone does not determine Tycho's target platform.
