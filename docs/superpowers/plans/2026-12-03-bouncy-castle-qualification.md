# Bouncy Castle qualification implementation plan

The [design](../specs/2026-12-03-bouncy-castle-qualification-design.md) defines the unchanged constraints; [the harness README](../../../qa/upstream-cleanups/README.md) defines source pins, execution and acceptance. Maven/JUnit remains authoritative.

## Required before qualification

- [ ] Run all 31 profiles on all 38 contexts (1,178 Apply/restore results) against the exact proposed product; retain inputs, generated sources, diagnostics and complete dependent-caller checks. No-edits still require execution and baseline identity.
- [ ] Run all eleven native test tasks for the baseline and every distinct changed delta, with complete test/vector inventories, fresh compilation and no new warnings. No partial dataset, missing profile/test, altered upstream test or overwritten generated edit may pass.
- [ ] Repair each exposed cleanup bug with a reproducing regression; run the combined suites and obtain final review on the exact source/runtime identity. Compiler/runtime evidence does not establish constant-time cryptographic behavior.
