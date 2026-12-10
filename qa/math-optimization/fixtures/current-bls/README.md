# Current BLS qualification fixtures

These are manual experiments for upstream commit
`156bb51e412b7a2d087282b0fd53c2122a2653ef`. They do not authorize a cleanup.
`JavaCurrentBlsCandidateTest` acquires that commit through the shared JGit
fixture, applies the patches in this order, compiles isolated production
cohorts, and runs the matching upstream and candidate JUnit suites:

1. `window.patch.gz`: local BC commit `0aeb3352ec8fc0f5f111b2c9da5f7fce2918002f`.
2. `denominator.patch.gz`: `f20ef6f7dbd21350d6072f2cd822bfac82407038`.
3. `norm.patch.gz`: `6e3c0cd391cde4b7d97da09d15fe4d34950cd7df`.
4. `projective.patch.gz`: `374411dbf82a6606548b0e6610bc7a0a88bfa373`.

The gzip files preserve standard unified diff context, including blank
context records required by JGit. Their uncompressed contents are ordinary
`git diff <parent> <commit> -- core/src` output. The projective experiment is
retained for reproducibility and rejected for automatic selection.

After the first three patches, `selected-tests.patch.gz` registers their new
regression tests in Bouncy Castle's normal `AllTests` aggregation. If the rejected
projective experiment is also applied, `projective-tests.patch.gz` registers its
additional test. These small packaging follow-ups leave all measured production
sources unchanged. The portable Maven fixture applies them in that order too.

`CurrentBlsCalls` prepares 16 deterministic inputs per complete consumer and
provides generic `Function<byte[], byte[]>` bridges. Its signing key is the
fixed public test value 7. Nothing here is a deployment credential.

See the [current measurement report](../../results/2026-12-10-current-bls/README.md)
for source and bytecode receipts, measured consumer boundaries, limitations,
selection decisions and Maven reproduction commands.
