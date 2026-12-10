# Scratch source-projection regression evidence

These are historical, serial Java 25 headless qualification runs for
`JavaScratchWorkspaceTest`. Each red test compiled and executed the original
and proposed Java before rejecting the unsound proposal. The values below are
the first observed disagreement, not estimated performance measurements.

| Run | Source-projection defect | Fresh / shared result | Outcome |
| --- | --- | --- | --- |
| control red | Mutable counted-loop bound | 10 / 12 | 1 expected failure, 0 errors |
| index red | Parenthesized local write retained an old index | 7 / 8 | 1 expected failure, 0 errors |
| array-write red | Parenthesized array write was modeled as a read | 0 / 10 | 1 expected failure, 0 errors |
| declaration red | Repeated local declaration retained its previous value | 1 / 4 | 1 expected failure, 0 errors |
| final focus | All corrections, including existing positive cases | Equal for accepted rewrites | 11 tests, 0 failures/errors/skips |

## Source binding

Every red run included uncommitted test additions. The first used the unchanged
`JavaScratchAccess.java` from `b2f113e2729f8051e66704522be044e2e2131d85`.
The second also included the uncommitted loop-control guard; the third additionally
included central local-binding unwrapping. Exact intermediate product snapshots
for those two runs were not retained, so their product hashes are deliberately
null in the receipt. Their diagnostic logs and recorded edit sequence establish
the observed regressions, without qualifying a complete commit tree.

The fourth red used the unchanged product file from
`d24956b3045d6b013a7bb2f08859fda51b616500`; its product and test hashes were
captured before execution. The final green working tree was committed afterward
as `b3a2082e07d6b27b022197de843ecadd56f0c74c`, with no intervening source edits.
The evidence commit itself was not executed. The receipt identifies preserved
test definitions separately from the product files tested at each stage.

## Receipt and scope

`verification.json` records exact selectors, results, log timestamps, compressed
and uncompressed SHA-256 digests, source-binding limits, SDK identity and runner
settings. Logs are gzip-compressed with a zero timestamp. Production and test
compiler input lists included the Scratch classes under `-Xlint:all -Werror`.
This evidence does not cover the Tycho/native `MathematicalScratchAssistTest` or
the complete repository suite. No additional runs were made to create the receipt.
