# Private array source adapter: Eclipse capture qualification

[Run 48837417004](https://github.com/carstenartur/sandbox/actions/runs/48837417004)
tested source `a8ebbff859c2be4e098becbba7a74d7bba586e63` with Java 25.0.5+8.
The selected Eclipse Help SWTBot suite passed all nine tests without errors,
failures or skips; the Maven build completed successfully. The final reproducibility
check found five changed mathematics capture receipts, so the overall job failed.

The five committed receipts were copied byte for byte from the completed verifier
artifact `16551914612`, SHA-256
`6c64847549c363bc11755ecefe522745424bcd857d19631e8b23d8b61b29f783`.
All 44 artifact manifest hashes were checked. Every PNG remained byte-identical.
Only the actual compiled adapter fingerprint and the explicit, disabled
`cleanup.mathematics.privateArrayStorage` profile entry changed in each receipt.
The source text, generated text and recorded SDK identity were preserved.

The original [SWTBot diagnostic archive](eclipse-help-swtbot-diagnostics.zip),
artifact `16550764956`, has SHA-256
`382935f906040512a3897bdaa8070195056f22fbcf35b72d355bd625a1e5ea2e`.
It retains the executed JUnit report and Eclipse log. The fresh screenshots
establish UI/capture provenance, not a measured runtime improvement. The next
CI run must independently reproduce the adopted baseline.
