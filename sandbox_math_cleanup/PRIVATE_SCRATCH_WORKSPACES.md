# Private scratch workspaces

`JavaScratchWorkspace` discovers a fixed-size primitive array allocated in a
private leaf method. Its resolved callers must form a closed synchronous
private call graph with one external entry. The leaf lends the array only to
source-defined private helpers. Every reference use is checked: retaining,
returning, comparing, capturing or passing the same array through another
parameter rejects the proposal. A borrower cannot re-enter a migrated method
while it is using the workspace.

`JavaScratchAccess` recovers the helpers' real reads and writes. Small exact
counted loops can supply definite initialization. Unknown loops and branches
contribute conservative reads and cannot establish writes. Dynamic masked
indices contribute all potentially addressed cells. Mutation of a counted
index or a binding used by its end or step, including parenthesized assignment
targets, rejects the loop proof. Other local writes invalidate recovered index
values before later accesses are inspected. Parenthesized scratch targets keep
the same read/write classification as direct targets. Integer overflow in the
count, conditional initialization, unknown index ranges and unsupported control
flow reject the source projection.

The Regelsuche `ScratchReuseSdk` independently verifies the resulting access
sequences. A cell read before being overwritten is safe only when no borrower
ever writes that cell, so that its initial zero survives every call. The
current source adapter requests a plan without resets; it does not silently
assume that every reused array contains zeros. The SDK can separately search
reset plans for other source consumers.

The emitted change adds one array in the external entry and passes it through
the private call graph. It retains call order, arithmetic, input reads and
output stores. Each entry invocation owns its workspace, including concurrent
calls through a shared engine. No field or global pool is introduced.
All changed private invocation bindings and documentation links are checked.
`JavaStructuralRewritePlan` compiles the complete source transition and binds
the original text and classpath to Apply and byte-exact Undo.

Allocation-failure timing can change. Native discovery therefore requires
explicit mathematical mode and the corresponding numeric kind. The generated
source and proposal label state the sufficient-heap contract. This capability
is a structural Quick Assist; it is not a save action.

## Native use

Enable mathematics and its explicit mathematical contract, select the primitive
kind used by the workspace (for example `LONG` for HQC), and invoke Quick Assist
inside an affected entry or private caller. Analysis runs in the existing
cancellable background job. Invoke Quick Assist again to review the structural
proposal. One Preview/Apply/Undo covers every declaration and call in the group.
Changing source, compiler inputs or the selected profile invalidates Apply;
Redo also rechecks the profile. Undo remains available to restore the original.

`MathematicalStructuralDiscovery` is the shared provider hook. Structural
discovery receives one quarter of the existing request work allowance;
ordinary mathematics receives the rest. Providers divide that reservation,
share the request deadline and cannot multiply the budget.

## Generic source and native controls

`JavaScratchWorkspaceTest` compiles original and generated recursive source
with Java 8 compatibility and strict diagnostics. It compares returned values
across different recursion sizes and primitive inputs, verifies byte-exact
Undo, and checks renamed methods, escapes, aliasing, overlapping borrowers,
stale reads, unknown initialization, selection, cancellation and shared budgets.

`MathematicalScratchAssistTest` exercises the ordinary background Quick Assist
with two independent source opportunities. It checks the selected family,
unchanged earlier source, profile and file exclusions, grouped Preview/Apply,
byte-exact Undo and consent checks before Redo.

```sh
./mvnw -f qa/math-optimization/pom.xml \
  -Dtest=JavaScratchWorkspaceTest test
```

These are source and integration controls, not timing measurements. This
scratch proof does not authorize scalarizing accumulation arrays or delaying
observable output stores; those require a separate dependence and effects
proof.
