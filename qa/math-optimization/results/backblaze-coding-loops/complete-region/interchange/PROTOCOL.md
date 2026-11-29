# Qualifying guarded loop interchange

Run the pinned Backblaze inventory and both Java profiles with the explicit
`cleanup.mathematics.tableLoopInterchange=true` option. The developer opts in
to exclusive access to the participating arrays throughout the call. Compare
one generated Java overlay per distinct set of source hashes.

1. Scan every one of the twelve registered encoders, including the upstream
   default. Check the six table-based sources and the six multiplication-based
   controls. Record the lookup orientation as well as whether the input
   reduction accumulates in a scalar or stores the first input term directly. Check the ordinary Apply output, exact Undo, clean compilation,
   parity and corruption detection against the unchanged source. Require both
   profiles to agree on which classes changed and on their output hashes.
2. Compare each compiled candidate to the same upstream class. Include
   disjoint and aliased rows, malformed tables, signed or overflowing windows
   and writes preceding an exception. Validate the actual guard choice on
   separate instrumented copies. Time the uninstrumented Apply output.
3. Reuse the [prefix timing protocol](../TIMING.md) and its fixed three
   geometries. All source and geometry choices are development-known. For
   every geometry, execute the twelve originals and every changed class in
   three fresh JVMs per implementation. Shuffle the 108 original fork identifiers already fixed by the baseline using
   Java `Random(4711)`. Insert each changed implementation's fork adjacent to
   its own original. The fork number, geometry index and sorted candidate
   index alternate which member runs first. Record all three timed windows from
   each fork, allocations, original/generated source hashes and the exact
   generated patch.
4. Report median, minimum and maximum fork throughput against each candidate's
   own original, the normal upstream default and the best original measured on
   the same geometry in this run. An improvement is clear on a geometry only
   when all three candidate fork rates exceed all three comparator rates.
   Report slower and overlapping cases as well. These ranges describe these
   runs on this host.
