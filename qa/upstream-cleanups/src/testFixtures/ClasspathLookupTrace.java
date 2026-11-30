/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.qa.cleanup;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.eclipse.jdt.core.ICompilationUnit;
import org.eclipse.jdt.core.IJavaElement;
import org.eclipse.jdt.core.IJavaProject;
import org.eclipse.jdt.core.IPackageFragmentRoot;
import org.eclipse.jdt.core.JavaCore;
import org.eclipse.jdt.core.JavaModelException;
import org.eclipse.jdt.core.WorkingCopyOwner;
import org.eclipse.jdt.internal.compiler.env.NameEnvironmentAnswer;
import org.eclipse.jdt.internal.compiler.impl.CompilerOptions;
import org.eclipse.jdt.internal.compiler.problem.DefaultProblemFactory;
import org.eclipse.jdt.internal.core.CompilationUnitProblemFinder;
import org.eclipse.jdt.internal.core.JavaProject;
import org.eclipse.jdt.internal.core.SearchableEnvironment;

/** Records the binary types ECJ actually resolves, including types reached through other binaries. */
final class ClasspathLookupTrace extends SearchableEnvironment {
    private final Set<String> binaryNames = new LinkedHashSet<>();

    private record SourceGroup(boolean test, int release, WorkingCopyOwner owner) {}

    private ClasspathLookupTrace(JavaProject project, SourceGroup group, boolean strict) throws JavaModelException {
        super(project, group.owner(), !group.test(), group.release());
        if (strict) checkAccessRestrictions = true;
    }

    @Override
    protected NameEnvironmentAnswer find(String typeName, String packageName, IPackageFragmentRoot[] moduleContext) {
        var answer = super.find(typeName, packageName, moduleContext);
        if (answer != null && answer.isBinaryType())
            binaryNames.add(new String(answer.getBinaryType().getName()).replace('/', '.'));
        return answer;
    }

    static Set<String> referencedTypes(IJavaProject project, ICompilationUnit[] units) throws Exception {
        Map<SourceGroup, List<ICompilationUnit>> groups = new LinkedHashMap<>();
        for (var unit : units) {
            if (!project.equals(unit.getJavaProject())) throw new IllegalArgumentException("Wrong trace project for " + unit);
            var root = (IPackageFragmentRoot) unit.getAncestor(IJavaElement.PACKAGE_FRAGMENT_ROOT);
            var group = new SourceGroup(root.getRawClasspathEntry().isTest(), JavaProject.getRelease(unit), unit.getOwner());
            groups.computeIfAbsent(group, ignored -> new ArrayList<>()).add(unit);
        }
        var names = new LinkedHashSet<String>();
        // When both access diagnostics are ignored, JDT's normal lookup can choose a different binary parent.
        boolean ignoresAccess = JavaCore.IGNORE.equals(project.getOption(JavaCore.COMPILER_PB_FORBIDDEN_REFERENCE, true))
                && JavaCore.IGNORE.equals(project.getOption(JavaCore.COMPILER_PB_DISCOURAGED_REFERENCE, true));
        for (var entry : groups.entrySet()) {
            names.addAll(traceGroup((JavaProject) project, entry.getKey(), entry.getValue(), true));
            if (ignoresAccess) names.addAll(traceGroup((JavaProject) project, entry.getKey(), entry.getValue(), false));
        }
        return Set.copyOf(names);
    }

    private static Set<String> traceGroup(JavaProject project, SourceGroup group, List<ICompilationUnit> units, boolean strict)
            throws JavaModelException {
        var trace = new ClasspathLookupTrace(project, group, strict);
        try {
            var options = project.getOptions(true);
            if (strict) options.replaceAll((key, value) -> key.startsWith(JavaCore.PLUGIN_ID + ".compiler.problem.")
                    && (JavaCore.IGNORE.equals(value) || JavaCore.INFO.equals(value)) ? JavaCore.WARNING : value);
            var compilerOptions = new CompilerOptions(options);
            compilerOptions.storeAnnotations = true;
            if (group.release() >= JavaProject.FIRST_MULTI_RELEASE) {
                long level = CompilerOptions.releaseToJDKLevel(group.release());
                compilerOptions.targetJDK = level;
                compilerOptions.complianceLevel = level;
                compilerOptions.sourceLevel = level;
                compilerOptions.release = true;
            }
            var pending = new LinkedHashSet<>(units);
            // The reconcile compiler also understands source-model answers from dependent projects.
            var compiler = new CompilationUnitProblemFinder(trace, org.eclipse.jdt.internal.compiler.DefaultErrorHandlingPolicies.proceedWithAllProblems(),
                    compilerOptions, result -> {
                        if (result.hasErrors()) throw new AssertionError("Incomplete lookup trace for " + new String(result.getFileName())
                                + ": " + Arrays.toString(result.getErrors()));
                        pending.remove(result.getCompilationUnit());
                    }, new DefaultProblemFactory()) {};
            compiler.useSingleThread = true;
            compiler.compile(units.toArray(org.eclipse.jdt.internal.compiler.env.ICompilationUnit[]::new));
            if (!pending.isEmpty()) throw new AssertionError("ECJ omitted units from lookup trace: " + pending);
            return trace.binaryNames;
        } finally {
            trace.cleanup();
        }
    }
}
