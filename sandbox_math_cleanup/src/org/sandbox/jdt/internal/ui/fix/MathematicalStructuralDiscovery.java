/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.internal.ui.fix;

import java.nio.file.Path;
import java.util.List;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.jdt.core.ICompilationUnit;
import org.eclipse.jdt.core.dom.CompilationUnit;
import org.sandbox.jdt.internal.corext.fix.math.JavaScratchWorkspace;
import org.sandbox.jdt.internal.corext.fix.math.JavaEffectPreservingReuse;
import org.sandbox.jdt.internal.corext.fix.math.MathCleanUpOptions;
import de.regelsuche.sdk.optimization.NumericKind;
import de.regelsuche.sdk.optimization.OptimizationGoal;

/** Shared background discovery hook for structural providers; never participates in save actions. */
final class MathematicalStructuralDiscovery {
    private MathematicalStructuralDiscovery() {}
    record Result(Optional<MathematicalStructuralChange> change, String diagnostic) {}
    @FunctionalInterface interface Provider {
        Optional<MathematicalStructuralChange> discover(CompilationUnit ast, String source, ICompilationUnit unit,
            MathCleanUpOptions options, int offset, int length, IProgressMonitor monitor) throws CoreException;
    }
    private static final List<Provider> PROVIDERS = List.of(MathematicalStructuralDiscovery::scratch, MathematicalStructuralDiscovery::effects);

    static Result discover(CompilationUnit ast, String source, ICompilationUnit unit,
            MathCleanUpOptions options, int offset, int length, IProgressMonitor monitor) throws CoreException {
        if (options.excludes(Path.of(unit.getPath().toPortableString())))
            return new Result(Optional.empty(), "EXCLUDED_FILE: File excluded by mathematics profile"); //$NON-NLS-1$
        if (!options.mathematicalOptIn() || options.workBudget() < PROVIDERS.size()) return new Result(Optional.empty(), ""); //$NON-NLS-1$
        // Providers share the reserved allowance; adding a provider cannot multiply the search budget.
        var values = new HashMap<>(options.toMap());
        values.put(MathCleanUpOptions.WORK_BUDGET, Long.toString(Math.max(1, options.workBudget() / PROVIDERS.size())));
        var share = MathCleanUpOptions.parse(values, options.targetJava());
        for (var provider : PROVIDERS) {
            try {
                var change = provider.discover(ast, source, unit, share, offset, length, monitor);
                if (change.isPresent()) return new Result(change, ""); //$NON-NLS-1$
            } catch (de.regelsuche.math.algorithms.certificates.CertificateWork.Stop exhausted) {
                return new Result(Optional.empty(), "Structural analysis: " + exhausted.getMessage()); //$NON-NLS-1$
            } catch (IllegalArgumentException unavailable) { /* Structural rejection leaves ordinary analysis available. */ }
        }
        return new Result(Optional.empty(), ""); //$NON-NLS-1$
    }

    private static Optional<MathematicalStructuralChange> effects(CompilationUnit ast, String source, ICompilationUnit unit,
            MathCleanUpOptions options, int offset, int length, IProgressMonitor monitor) throws CoreException {
        if (!options.kinds().contains(NumericKind.INT) || options.goal() != OptimizationGoal.LOWER_ESTIMATED_RUNTIME)
            return Optional.empty();
        if (ast.getLength() != source.length() || java.util.Arrays.stream(ast.getProblems()).anyMatch(problem -> problem.isError()))
            return Optional.empty();
        String path = unit.getPath().removeFirstSegments(1).toPortableString();
        // The current effect API qualifies a closed source unit against the running JDK only. Project
        // dependencies fail closed; this does not scan or borrow an unbudgeted binary classpath.
        var proposal = JavaEffectPreservingReuse.analyze(Map.of(path, source), path, List.of(), options.targetJava(),
            offset, length, options.optimizationBudget(options.workBudget()), monitor);
        if (proposal.isEmpty()) return Optional.empty();
        var candidate = proposal.orElseThrow();
        if (!options.kinds().containsAll(candidate.numericKinds())) return Optional.empty();
        return Optional.of(MathematicalStructuralChange.preview("Reuse primitive byte computation and retain checks", //$NON-NLS-1$
            Map.of(path, unit), candidate.sources(), monitor, candidate::inspectionWork));
    }

    private static Optional<MathematicalStructuralChange> scratch(CompilationUnit ast, String source, ICompilationUnit unit,
            MathCleanUpOptions options, int offset, int length, IProgressMonitor monitor) throws CoreException {
        var result = JavaScratchWorkspace.discover(ast, source, offset, length, options.optimizationBudget(options.workBudget()), monitor);
        if (List.of("WORK_LIMIT", "TERM_LIMIT", "TIME_LIMIT", "CANCELLED").contains(result.reason())) //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
            throw new de.regelsuche.math.algorithms.certificates.CertificateWork.Stop(result.reason());
        if (result.candidate().isEmpty()) return Optional.empty();
        if (options.kinds().stream().noneMatch(kind -> kind.name().equalsIgnoreCase(result.candidate().orElseThrow().elementType())))
            return Optional.empty();
        String path = unit.getPath().removeFirstSegments(1).toPortableString();
        var plan = result.candidate().orElseThrow().verifyWorkspace(path, unit, monitor);
        return Optional.of(MathematicalStructuralChange.preview("Reuse private scratch workspace (sufficient heap)", //$NON-NLS-1$
            Map.of(path, unit), plan, monitor, result.candidate().orElseThrow()::inspectionWork));
    }
}
