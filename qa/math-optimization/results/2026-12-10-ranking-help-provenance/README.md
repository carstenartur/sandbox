# Mathematics Help provenance after the ranking repair

The compiled mathematics adapter changed with the source-relative modular
ranking repair in [PR #2065](https://github.com/carstenartur/sandbox/pull/2065).
The five Help provenance files now contain the exact JSON bytes emitted by the
completed native screenshot capture. Their only changed field is
`evidence.adapterClassesSha256`:

- Previous: `f2bfe027a8970f2faf11492fcb8c646017097044440b57f7896183aeb3c03262`
- Captured: `f825e881eedd106a6eb6206a82ac5e277591ea3eaf76943bfc7e0af6ebbd1757`

All five mathematics PNGs are byte-identical to their committed baselines.
The profiles, SDK identity, source identities, before/after source and other
provenance fields remain byte-identical. In particular, the emitted SDK
revision remains `5ea2e01fa92b19483bd51b322285d43860984b25` with SHA-256
`7e23502e6a91b9cb61b62293b28b845ced3eb5aa52d38ba5f8cb2ef468f81e6f`.

## Native capture and original evidence

[Run 48614305123, job 149394816129](https://github.com/carstenartur/sandbox/actions/runs/48614305123/job/149394816129)
checked out CI merge `88ff16a9538b8c678d9810249df2d75d86d05bb0`, combining PR
head `071f6711e3b60d9e163baf8c5edb74c224b9eb86` with main
`301a4c9162235d5d33cbf26f38aae496f42078d7`. All nine actual SWTBot screenshot
scenarios passed: zero failures, errors or skips, in 443.462 seconds.
The subsequent reproducibility step failed on the five stale JSON files.
The workflow run therefore remains recorded as failed.

- [Generated artifact 16438776735](https://github.com/carstenartur/sandbox/actions/runs/48614305123/artifacts/16438776735): ZIP SHA-256 `38deb6e59b21dacd23245468bfaad38e5c3b8c588765a6ec8ebbf1c57485fd4b`.
- [Diagnostic artifact 16438887686](https://github.com/carstenartur/sandbox/actions/runs/48614305123/artifacts/16438887686): ZIP SHA-256 `9b14a974e32bb806275a0e15fd31af2c71a756a7a37afef23355713fa4e8e589`.
- [Receipt](receipt.json): source identities, all affected file hashes, the nine scenario names and local verifier results.
- [Original SWTBot XML, gzip-compressed](TEST-org.sandbox.jdt.ui.helper.views.SandboxHelpScreenshotsMergeGateSWTBotTest.xml.gz): decompresses byte-for-byte to the diagnostic artifact member, SHA-256 `e8d52cbe7fc1bba109a525c45b1c6c5127fa2d5c62a21a32c2521c818b321c7d`.
- [CI log excerpt](ci-log-excerpt.txt): checkout, native result, exact failure and artifact identities.

## Existing JFace permutation check

Of the 44 generated files, only the five JSON files and two JFace PNGs differ.
The generated artifact's complete SHA-256 manifest passed locally. The two
JFace differences are the exact LTK two-file row permutation already allowed
by the existing workflow. Its early JSON failure had prevented those two
checks from running in CI.

The unchanged `VerifyHelpScreenshotRowPermutation.java` was run locally with
Temurin 25.0.5+8 on both original/generated pairs. Both returned exit 0 and
reported an exact two-row permutation; [stdout is retained](row-permutations.txt).
Every other pixel must match under that verifier. The committed JFace PNGs,
workflow, verifier and thresholds remain unchanged.

From the repository root, after extracting the generated artifact:

```bash
artifact_files=/path/to/extracted/generated-help-screenshot-evidence/files
java .github/scripts/VerifyHelpScreenshotRowPermutation.java \
  sandbox_jface_cleanup_help/images/jface-cleanup-real-preview-diff-step.png \
  "$artifact_files/sandbox_jface_cleanup_help/images/jface-cleanup-real-preview-diff-step.png"
java .github/scripts/VerifyHelpScreenshotRowPermutation.java \
  sandbox_jface_cleanup_help/images/jface-cleanup-real-preview-multi-file-selection.png \
  "$artifact_files/sandbox_jface_cleanup_help/images/jface-cleanup-real-preview-multi-file-selection.png"
sha256sum -c qa/math-optimization/results/2026-12-10-ranking-help-provenance/sha256.txt
```

This receipt preserves the completed native run and two local image checks.
It does not represent another SWTBot run or a successful workflow rerun on the
subsequent provenance-only repair commit.
