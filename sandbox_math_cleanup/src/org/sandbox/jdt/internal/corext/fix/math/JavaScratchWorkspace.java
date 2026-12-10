/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.internal.corext.fix.math;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.jdt.core.ICompilationUnit;
import org.eclipse.jdt.core.JavaCore;
import org.eclipse.jdt.core.JavaModelException;
import org.eclipse.jdt.core.dom.*;
import de.regelsuche.math.algorithms.certificates.CertificateWork;
import de.regelsuche.math.algorithms.iteration.IterationLimits;
import de.regelsuche.math.algorithms.planning.ScratchReuse;
import de.regelsuche.sdk.optimization.OptimizationBudget;
import de.regelsuche.sdk.optimization.ScratchReuseSdk;

/** Source-proved reuse of one nonescaping leaf scratch array across synchronous private recursion. */
public final class JavaScratchWorkspace {
    private JavaScratchWorkspace() {}

    public record Analysis(Optional<Candidate> candidate, String reason, long work) {}

    /** A closed source-bound proposal; further structural replay shares the discovery account and deadline. */
    public static final class Candidate {
        private final String original, replacement;
        private final List<JavaStructuralRewritePlan.Invocation> calls;
        private final ScratchReuse.Verified initialization;
        private final List<Span> selections;
        private final String elementType;
        private final CertificateWork account;
        private final long deadline;
        private Candidate(String original, String replacement, List<JavaStructuralRewritePlan.Invocation> calls,
                ScratchReuse.Verified initialization, List<Span> selections, String elementType, CertificateWork account, long deadline) {
            this.original = original; this.replacement = replacement;
            this.calls = List.copyOf(calls); this.initialization = initialization;
            this.selections = List.copyOf(selections);
            this.elementType = elementType;
            this.account = account; this.deadline = deadline;
        }
        public ScratchReuse.Verified initialization() { return initialization; }
        public String original() { return original; }
        public String replacement() { return replacement; }
        public String elementType() { return elementType; }
        /** Native preview construction belongs to the same reserved inspection allowance. */
        public void inspectionWork(long amount) { account.charge(amount); }
        public boolean selected(int offset, int length) {
            if (offset < 0 || length < 0) return false;
            return selections.stream().anyMatch(span -> span.selected(offset, length));
        }
        public JavaStructuralRewritePlan verify(Map<String, String> sources, String unit, List<String> classpath,
                int targetJava, IProgressMonitor monitor) {
            account.charge(original.length());
            if (!original.equals(sources.get(unit))) throw JavaScratchAccess.unavailable();
            var changed = new HashMap<>(sources);
            changed.put(unit, replacement);
            return JavaStructuralRewritePlan.verify(sources, changed, classpath, targetJava, calls, bounded(monitor), account::charge);
        }
        public JavaStructuralRewritePlan verifyWorkspace(String path, ICompilationUnit unit, IProgressMonitor monitor)
                throws JavaModelException {
            account.charge(original.length());
            if (!original.equals(unit.getSource())) throw JavaScratchAccess.unavailable();
            return JavaStructuralRewritePlan.verifyWorkspace(Map.of(path, unit), Map.of(path, replacement), calls, bounded(monitor), account::charge);
        }
        private IProgressMonitor bounded(IProgressMonitor monitor) {
            return boundedMonitor(monitor, deadline);
        }
    }

    private static IProgressMonitor boundedMonitor(IProgressMonitor monitor, long deadline) {
        return new org.eclipse.core.runtime.ProgressMonitorWrapper(monitor == null ? new org.eclipse.core.runtime.NullProgressMonitor() : monitor) {
            @Override public boolean isCanceled() {
                return super.isCanceled() || Thread.currentThread().isInterrupted() || System.nanoTime() - deadline >= 0;
            }
        };
    }

    /** Discover against the resolved project AST. All proofs and scans debit one request budget. */
    public static Analysis discover(CompilationUnit ast, String source, OptimizationBudget budget, IProgressMonitor monitor) {
        return discover(ast, source, -1, 0, budget, monitor);
    }

    /** Discover the first independently verified workspace intersecting the selection.
     * Offset {@code -1}, length {@code 0} requests the first whole-file candidate; a
     * concrete selection is half-open, with a zero length denoting the cursor.
     * Unselected opportunities are skipped before borrower proof and emission.
     */
    public static Analysis discover(CompilationUnit ast, String source, int selectionOffset, int selectionLength,
            OptimizationBudget budget, IProgressMonitor monitor) {
        selection(source, selectionOffset, selectionLength);
        long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(budget.timeoutMillis());
        var work = new CertificateWork(new IterationLimits(budget.maximumWork(), budget.maximumStates(), budget.timeoutMillis()),
            () -> monitor != null && monitor.isCanceled());
        try {
            work.charge(1L + source.length() / 16);
            if (source.length() > 1_000_000 || ast.getLength() != source.length()) throw new IllegalArgumentException("SCRATCH_SOURCE_SIZE"); //$NON-NLS-1$
            var parser = ASTParser.newParser(ast.getAST().apiLevel());
            boolean[] documentation = {false};
            ast.accept(new ASTVisitor(true) {
                @Override public void preVisit(ASTNode node) { work.charge(1); }
                @Override public boolean visit(Javadoc comment) { documentation[0] = true; return false; }
            });
            parser.setCompilerOptions(Map.of(JavaCore.COMPILER_DOC_COMMENT_SUPPORT,
                documentation[0] ? JavaCore.ENABLED : JavaCore.DISABLED));
            parser.setSource(source.toCharArray());
            var fresh = (CompilationUnit) parser.createAST(boundedMonitor(monitor, deadline));
            if (!ast.subtreeMatch(new ASTMatcher(true), fresh)) throw new IllegalArgumentException("SCRATCH_SOURCE_STALE_AST"); //$NON-NLS-1$
            ast.accept(new ASTVisitor() { @Override public void preVisit(ASTNode node) { work.charge(1); } });
            for (var problem : ast.getProblems()) if (problem.isError())
                throw new IllegalArgumentException("SCRATCH_SOURCE_JAVA_ERROR: " + problem.getMessage()); //$NON-NLS-1$
            for (Object declaration : ast.types()) if (declaration instanceof TypeDeclaration type) {
                if (type.getTypes().length != 0 || type.getMethods().length > 128) continue;
                var opportunities = new ArrayList<VariableDeclarationFragment>();
                type.accept(new ASTVisitor() {
                    @Override public void preVisit(ASTNode node) { work.charge(1); }
                    @Override public boolean visit(VariableDeclarationFragment variable) {
                        if (variable.getInitializer() instanceof ArrayCreation) opportunities.add(variable);
                        return true;
                    }
                });
                for (var allocation : opportunities) {
                    work.charge(1);
                    try {
                        var candidate = prepare(type, allocation, source, selectionOffset, selectionLength, budget, work, deadline, monitor);
                        if (candidate != null) return new Analysis(Optional.of(candidate), "VERIFIED", work.used()); //$NON-NLS-1$
                    } catch (IllegalArgumentException unsupported) { /* Another allocation can still be eligible. */ }
                }
            }
            return new Analysis(Optional.empty(), "NO_PRIVATE_SCRATCH_WORKSPACE", work.used()); //$NON-NLS-1$
        } catch (CertificateWork.Stop stop) {
            return new Analysis(Optional.empty(), stop.getMessage(), work.used());
        } catch (IllegalArgumentException unavailable) {
            return new Analysis(Optional.empty(), unavailable.getMessage(), work.used());
        }
    }

    /** Headless discovery uses the same resolved source consumer as the native Quick Assist. */
    public static Analysis analyze(Map<String, String> sources, String unit, List<String> classpath, int targetJava,
            OptimizationBudget budget, IProgressMonitor monitor) {
        return analyze(sources, unit, classpath, targetJava, -1, 0, budget, monitor);
    }

    /** Selection-aware headless entry with the same account, deadline and whole-file convention as discovery. */
    public static Analysis analyze(Map<String, String> sources, String unit, List<String> classpath, int targetJava,
            int selectionOffset, int selectionLength, OptimizationBudget budget, IProgressMonitor monitor) {
        long start = System.nanoTime(), preparation = 1;
        if (monitor != null && monitor.isCanceled()) throw new org.eclipse.core.runtime.OperationCanceledException();
        if (sources.size() > 24) return new Analysis(Optional.empty(), "SCRATCH_SOURCE_LIMIT", 0); //$NON-NLS-1$
        String selectedSource = sources.get(unit);
        if (selectedSource == null) return new Analysis(Optional.empty(), "SCRATCH_UNIT_NOT_FOUND", 0); //$NON-NLS-1$
        selection(selectedSource, selectionOffset, selectionLength);
        long characters = 0;
        for (String text : sources.values()) {
            characters += text.length();
            preparation += 1L + text.length() / 16;
        }
        if (characters > 1_000_000) return new Analysis(Optional.empty(), "SCRATCH_SOURCE_LIMIT", 0); //$NON-NLS-1$
        if (preparation >= budget.maximumWork()) return new Analysis(Optional.empty(), "WORK_LIMIT", 0); //$NON-NLS-1$
        sources = Map.copyOf(sources);
        var bounded = boundedMonitor(monitor, start + java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(budget.timeoutMillis()));
        Path temporary = null;
        try {
            temporary = Files.createTempDirectory("scratch-source-"); //$NON-NLS-1$
            for (var entry : sources.entrySet()) {
                Path path = temporary.resolve(entry.getKey()).normalize();
                Path directory = path.getParent();
                if (!path.startsWith(temporary) || path.equals(temporary) || directory == null
                        || entry.getValue().length() > 1_000_000) throw JavaScratchAccess.unavailable();
                Files.createDirectories(directory);
                Files.writeString(path, entry.getValue());
            }
            var parser = ASTParser.newParser(AST.getJLSLatest());
            var options = new HashMap<String, String>();
            JavaCore.setComplianceOptions(targetJava == 8 ? "1.8" : Integer.toString(targetJava), options); //$NON-NLS-1$
            options.put(JavaCore.COMPILER_DOC_COMMENT_SUPPORT, JavaCore.ENABLED);
            parser.setCompilerOptions(options);
            parser.setSource(selectedSource.toCharArray());
            parser.setUnitName(unit);
            parser.setResolveBindings(true);
            parser.setEnvironment(classpath.toArray(String[]::new), new String[] { temporary.toString() },
                new String[] { "UTF-8" }, true); //$NON-NLS-1$
            var ast = (CompilationUnit) parser.createAST(bounded);
            long remainingTime = budget.timeoutMillis() - java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
            if (remainingTime < 1) return new Analysis(Optional.empty(), "TIME_LIMIT", preparation); //$NON-NLS-1$
            var remaining = new OptimizationBudget(budget.maximumWork() - preparation, budget.maximumStates(),
                budget.maximumCandidates(), remainingTime);
            var result = discover(ast, selectedSource, selectionOffset, selectionLength, remaining, monitor);
            return new Analysis(result.candidate(), result.reason(), preparation + result.work());
        } catch (IOException failure) { throw new UncheckedIOException(failure);
        } finally {
            if (temporary != null) try (var files = Files.walk(temporary)) {
                for (var file : files.sorted(Comparator.reverseOrder()).toList()) Files.delete(file);
            } catch (IOException failure) { throw new UncheckedIOException(failure); }
        }
    }

    private static Candidate prepare(TypeDeclaration type, VariableDeclarationFragment variable, String source,
            int selectionOffset, int selectionLength, OptimizationBudget budget, CertificateWork work, long deadline, IProgressMonitor monitor) {
        if (!(variable.getParent() instanceof VariableDeclarationStatement allocation) || allocation.fragments().size() != 1
                || !(allocation.getParent() instanceof Block body) || !(body.getParent() instanceof MethodDeclaration leaf)
                || !Modifier.isPrivate(leaf.getModifiers()) || leaf.isConstructor()
                || !(variable.getInitializer() instanceof ArrayCreation creation) || creation.getInitializer() != null
                || creation.dimensions().size() != 1 || creation.getType().getDimensions() != 1
                || !creation.getType().getElementType().isPrimitiveType()) return null;
        if (!(((Expression) creation.dimensions().get(0)).resolveConstantExpressionValue() instanceof Integer cells)
                || cells < 1 || cells > 256 || variable.resolveBinding() == null) return null;
        var methods = new LinkedHashMap<String, MethodDeclaration>();
        var calls = new ArrayList<MethodInvocation>();
        for (var method : type.getMethods()) {
            if (method.resolveBinding() == null || method.getBody() == null) continue;
            methods.put(key(method.resolveBinding()), method);
            method.getBody().accept(new ASTVisitor() {
                @Override public void preVisit(ASTNode node) { work.charge(1); }
                @Override public boolean visit(MethodInvocation call) { calls.add(call); return true; }
                @Override public boolean visit(LambdaExpression node) { throw JavaScratchAccess.unavailable(); }
                @Override public boolean visit(AnonymousClassDeclaration node) { throw JavaScratchAccess.unavailable(); }
                @Override public boolean visit(TypeDeclarationStatement node) { throw JavaScratchAccess.unavailable(); }
                @Override public boolean visit(ExpressionMethodReference node) { throw JavaScratchAccess.unavailable(); }
                @Override public boolean visit(TypeMethodReference node) { throw JavaScratchAccess.unavailable(); }
            });
        }
        var migrated = new HashSet<String>();
        migrated.add(key(leaf.resolveBinding()));
        var entries = new HashSet<MethodDeclaration>();
        boolean expanded;
        do {
            expanded = false;
            for (var call : calls) {
                work.charge(1);
                if (!migrated.contains(key(call.resolveMethodBinding()))) continue;
                MethodDeclaration caller = enclosing(call);
                if (caller == null || caller.isConstructor()) throw JavaScratchAccess.unavailable();
                if (Modifier.isPrivate(caller.getModifiers())) expanded |= migrated.add(key(caller.resolveBinding()));
                else entries.add(caller);
            }
        } while (expanded);
        if (entries.size() != 1 || migrated.size() < 2) return null;
        boolean repeated = false;
        for (String identity : migrated) {
            work.charge(calls.size());
            var method = methods.get(identity);
            long sequentialRecursion = calls.stream().filter(call -> identity.equals(key(call.resolveMethodBinding()))
                && enclosing(call) == method && call.getParent() instanceof ExpressionStatement statement
                && statement.getParent() == method.getBody()).count();
            if (sequentialRecursion >= 2) repeated = true;
        }
        if (!repeated) return null;
        MethodDeclaration entry = entries.iterator().next();
        var selections = new ArrayList<Span>();
        selections.add(new Span(entry.getStartPosition(), entry.getStartPosition() + entry.getLength()));
        for (String identity : migrated) {
            work.charge(1); var method = methods.get(identity);
            selections.add(new Span(method.getStartPosition(), method.getStartPosition() + method.getLength()));
        }
        work.charge(selections.size());
        if (selectionOffset >= 0 && selections.stream().noneMatch(span -> span.selected(selectionOffset, selectionLength))) return null;
        // A borrower cannot call a migrated method while its workspace is live, even indirectly.
        for (var call : calls) if (enclosing(call) == leaf && migrated.contains(key(call.resolveMethodBinding())))
            throw JavaScratchAccess.unavailable();
        var borrowers = new ArrayList<ScratchReuse.Borrower>();
        var helperParameters = new HashSet<String>();
        var names = new ArrayList<SimpleName>();
        leaf.getBody().accept(new ASTVisitor() {
            @Override public void preVisit(ASTNode node) { work.charge(1); }
            @Override public boolean visit(SimpleName name) {
                if (!variable.resolveBinding().isEqualTo(name.resolveBinding())) return true;
                if (name == variable.getName()) return true;
                if (!(name.getParent() instanceof MethodInvocation call) || !call.arguments().contains(name))
                    throw JavaScratchAccess.unavailable();
                var target = methods.get(key(call.resolveMethodBinding()));
                int index = call.arguments().indexOf(name);
                if (target == null || !Modifier.isPrivate(target.getModifiers()) || target.resolveBinding().isVarargs()
                        || migrated.contains(key(target.resolveBinding()))) throw JavaScratchAccess.unavailable();
                int occurrences = 0;
                for (Object argument : call.arguments()) if (argument instanceof SimpleName value
                        && variable.resolveBinding().isEqualTo(value.resolveBinding())) occurrences++;
                if (occurrences != 1) throw JavaScratchAccess.unavailable();
                var parameter = (SingleVariableDeclaration) target.parameters().get(index);
                String parameterKey = parameter.resolveBinding().getKey();
                if (helperParameters.add(parameterKey))
                    borrowers.add(JavaScratchAccess.inspect(target, parameter.resolveBinding(), cells, work));
                names.add(name);
                return true;
            }
        });
        if (names.isEmpty() || borrowers.isEmpty()) return null;
        var remaining = work.remainingLimits();
        var checked = ScratchReuseSdk.verify(new ScratchReuse.Plan(cells, List.of()), borrowers,
            new OptimizationBudget(remaining.maximumWork(), remaining.maximumTerms(), budget.maximumCandidates(),
                remaining.timeoutMillis()), () -> monitor != null && monitor.isCanceled());
        work.chargeCompleted(checked.work());
        var initialization = checked.verified().orElseThrow(JavaScratchAccess::unavailable);
        String element = creation.getType().getElementType().toString();
        String workspace = "scratch"; //$NON-NLS-1$
        while (source.contains(workspace)) workspace += "_"; //$NON-NLS-1$
        var edits = new ArrayList<Edit>();
        int allocationStart = allocation.getStartPosition();
        int lineStart = source.lastIndexOf('\n', allocationStart - 1) + 1;
        if (source.substring(lineStart, allocationStart).isBlank()) allocationStart = lineStart;
        edits.add(new Edit(allocationStart, allocation.getStartPosition() + allocation.getLength() - allocationStart, "")); //$NON-NLS-1$
        for (var name : names) edits.add(new Edit(name.getStartPosition(), name.getLength(), workspace));
        int insertion = entry.getBody().getStartPosition() + 1;
        edits.add(new Edit(insertion, 0, "\n        // Private scratch reuse assumes sufficient heap.\n        " //$NON-NLS-1$
            + element + "[] " + workspace + " = new " + element + "[" + cells + "];")); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
        for (String identity : migrated) {
            var method = methods.get(identity);
            append(edits, method.parameters(), source.indexOf('(', method.getName().getStartPosition()) + 1,
                element + "[] " + workspace); //$NON-NLS-1$
        }
        var expected = new ArrayList<JavaStructuralRewritePlan.Invocation>();
        for (var call : calls) if (migrated.contains(key(call.resolveMethodBinding()))) {
            append(edits, call.arguments(), source.indexOf('(', call.getName().getStartPosition()) + 1, workspace);
        }
        // Exact aggregate invocation counts bind every migrated overload, including recursive calls.
        for (var caller : type.getMethods()) for (String target : migrated) {
            int count = 0;
            for (var call : calls) if (enclosing(call) == caller && target.equals(key(call.resolveMethodBinding()))) count++;
            if (count == 0) continue;
            var oldCaller = method(caller.resolveBinding(), false, element);
            var oldTarget = method(methods.get(target).resolveBinding(), false, element);
            var newCaller = method(caller.resolveBinding(), migrated.contains(key(caller.resolveBinding())), element);
            var newTarget = method(methods.get(target).resolveBinding(), true, element);
            expected.add(new JavaStructuralRewritePlan.Invocation(oldCaller, oldTarget, count, 0));
            expected.add(new JavaStructuralRewritePlan.Invocation(newCaller, newTarget, 0, count));
        }
        type.accept(new ASTVisitor(true) {
            @Override public boolean visit(MethodRef reference) {
                if (reference.resolveBinding() instanceof IMethodBinding target && migrated.contains(key(target)))
                    append(edits, reference.parameters(), source.indexOf('(', reference.getName().getStartPosition()) + 1, element + "[]"); //$NON-NLS-1$
                return true;
            }
        });
        var generated = new StringBuilder(source);
        int previous = source.length();
        for (var edit : edits.stream().sorted(Comparator.comparingInt(Edit::start).reversed()).toList()) {
            work.charge(1);
            if (edit.start() + edit.length() > previous) throw JavaScratchAccess.unavailable();
            generated.replace(edit.start(), edit.start() + edit.length(), edit.text());
            previous = edit.start();
        }
        return new Candidate(source, generated.toString(), expected, initialization, selections, element, work, deadline);
    }

    private record Span(int start, int end) {
        boolean selected(int offset, int length) {
            return length == 0 ? offset >= start && offset < end : offset < end && (long) offset + length > start;
        }
    }
    private static void selection(String source, int offset, int length) {
        if (offset < -1 || length < 0 || offset == -1 && length != 0 || offset > source.length()
                || offset >= 0 && (long) offset + length > source.length())
            throw new IllegalArgumentException("SCRATCH_SELECTION_RANGE"); //$NON-NLS-1$
    }
    private record Edit(int start, int length, String text) {}
    private static void append(List<Edit> edits, List<?> values, int emptyPosition, String value) {
        if (values.isEmpty()) edits.add(new Edit(emptyPosition, 0, value));
        else {
            var last = (ASTNode) values.get(values.size() - 1);
            edits.add(new Edit(last.getStartPosition() + last.getLength(), 0, ", " + value)); //$NON-NLS-1$
        }
    }
    private static MethodDeclaration enclosing(ASTNode node) {
        while (node != null && !(node instanceof MethodDeclaration)) node = node.getParent();
        return (MethodDeclaration) node;
    }
    private static String key(IMethodBinding binding) {
        return binding == null ? "" : binding.getMethodDeclaration().getKey(); //$NON-NLS-1$
    }
    private static JavaStructuralRewritePlan.Method method(IMethodBinding binding, boolean migrated, String element) {
        var parameters = new ArrayList<>(Arrays.stream(binding.getParameterTypes()).map(type -> type.getErasure().getQualifiedName()).toList());
        if (migrated) parameters.add(element + "[]"); //$NON-NLS-1$
        return new JavaStructuralRewritePlan.Method(binding.getDeclaringClass().getQualifiedName(), binding.getName(), parameters,
            binding.getReturnType().getErasure().getQualifiedName());
    }
}
