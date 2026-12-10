# General source-adapter integration

This follow-up qualifies the ordinary Java source paths added after the
[original integration cohort](../2026-12-10-generic-integration/README.md).
It retains that earlier cohort and its benchmark identities unchanged.

## Implemented behavior

| Area | General behavior and boundary |
| --- | --- |
| Quadratic value denominators | Source-proved immutable two-component `BigInteger` values, direct modular arithmetic, actual norm inverse, coefficient-cell guards and ordinary independent replay. Renamed classes and prime/composite moduli are covered. |
| Structural proposals | File exclusions apply to ordinary and Quick Assist discovery. Cursor selection filters source regions during discovery, so an earlier unselected region cannot hide a later selected one. |
| Optimization metadata | An undocumented method receives an ordinary comment. Existing authored Javadocs retain their form. Budgeted adjacent-comment inspection preserves offsets and prevents duplicate application, including one-line classes. |

The new denominator path is part of ordinary analysis. It does not infer a field
law from a class name or source hash. The older `JavaQuadraticDenominatorOptimizer`
remains a separate pinned BC fallback. Barrett source projection is a subsequent
development; this record does not claim it or a general Montgomery/limb proof.
Unit conditions, exceptions, initialization, original effects and fallback remain
part of the source contract. No runtime improvement is inferred from these tests.

## Qualification

The clean combined Maven headless run on local source `90123679080e19f082517fd765009ff471851e53`,
tree `2a4ffc7557065645900810176a2cc3ba9ea39362`, passed **1,588 recorded tests**:
**1,563 executed, 25 conditional skips, zero failures or errors**, in 185 reports.
It used Temurin 25.0.5+8, Maven 3.9.16 and the existing qualified SDK source
`b751986dae5df13e0171964e988319e4030518bd`. The clean run took 5:53 minutes;
this duration is a test-run observation, not an optimization benchmark.

```bash
mvn -f qa/math-optimization/pom.xml clean test
```

Separate focused runs passed 19 exclusion tests, seven denominator/source tests
including the unchanged legacy BC fixture, 14 structural-selection tests, and
61 metadata/denominator/tail/power/contract tests. These overlapping suites are
not added to the combined total. The selection tests compile and execute both
independent regions and check actual Apply/Undo behavior.

The final native package build passed all nine reactor modules, strict ECJ
compilation and applicable SpotBugs checks. It compiled the new source and
selection fixtures. This run used `-DskipTests`: **native UI tests were not
executed locally**. Its compiled module inputs are byte-identical between the
component source `4af77092cb3c1606db02e468c40dcd2bfc29585d` and the combined source.

The independent [SWT release record](../2026-12-10-swt-release/README.md) contains
the successful hosted native/full-upstream A/B qualification and the later
wrapper-contract repair. It is not counted as a local Eclipse UI execution.

`verification.json` binds all source/SDK identities and compressed original
logs. It records no new benchmark result or ordinary-PR merge. The reference
branch remains a review source; ordinary follow-up PRs must be created from
updated `main` after their prerequisites are integrated.
