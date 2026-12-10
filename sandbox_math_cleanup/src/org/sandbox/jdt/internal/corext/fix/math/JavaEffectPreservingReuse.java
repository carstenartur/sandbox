/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.internal.corext.fix.math;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.jdt.core.JavaCore;
import org.eclipse.jdt.core.dom.*;
import de.regelsuche.math.algorithms.planning.EffectPreservingReuse;
import de.regelsuche.math.algorithms.planning.EffectPreservingReuse.*;
import de.regelsuche.sdk.optimization.EffectPreservingReuseSdk;
import de.regelsuche.sdk.optimization.NumericKind;
import de.regelsuche.sdk.optimization.OptimizationBudget;

/** Shares a closed primitive byte computation while executing every original policy/check prefix.
 * Discovery is deliberately source-based: an opaque digest or mutable static array is not pure.
 * The structural plan retains both call argument evaluations and fresh result arrays.
 */
public final class JavaEffectPreservingReuse {
    public static final class Proposal {
        private final JavaStructuralRewritePlan sources;
        private final EffectPreservingReuse.Verified proof;
        private final JavaValueSourceSummary.Work work;
        private final List<Span> selections;
        private final Set<NumericKind> numericKinds;
        private Proposal(JavaStructuralRewritePlan sources, EffectPreservingReuse.Verified proof,
                JavaValueSourceSummary.Work work, List<Span> selections, Set<NumericKind> numericKinds) {
            this.sources = sources; this.proof = proof; this.work = work; this.selections = List.copyOf(selections);
            this.numericKinds = Set.copyOf(numericKinds);
        }
        public JavaStructuralRewritePlan sources() { return sources; }
        public EffectPreservingReuse.Verified proof() { return proof; }
        /** Declared and promoted numeric types in the computation being reused. */
        public Set<NumericKind> numericKinds() { return numericKinds; }
        /** Native source/binary inspection continues the same discovery allowance and deadline. */
        public void inspectionWork(long amount) { work.charge(amount); }
        /** A caller or helper selection may expose the complete, indivisible structural proposal. */
        public boolean selected(int offset, int length) {
            if (offset < 0 || length < 0) return false;
            return selections.stream().anyMatch(span -> span.selected(offset, length));
        }
    }
    private record Span(int start, int end) {
        static Span of(ASTNode node) { return new Span(node.getStartPosition(), node.getStartPosition() + node.getLength()); }
        boolean selected(int offset, int length) {
            return length == 0 ? offset >= start && offset < end : offset < end && (long) offset + length > start;
        }
    }
    private record Helper(MethodDeclaration method, VariableDeclarationFragment result, List<Statement> effects,
            List<Statement> computation, Set<String> parameters) { }
    private record Call(MethodInvocation call, VariableDeclarationFragment result, Block block) { }
    private record Edit(int offset, int length, String text) { }
    private JavaEffectPreservingReuse() { }

    /** One independently replayed proposal; unsupported source stays unchanged. All supplied units
     * and binary classpaths are bound by the existing structural Apply/Undo freshness checks. */
    public static Optional<Proposal> analyze(Map<String, String> sources, String unitName,
            List<String> classpath, int targetJava, OptimizationBudget budget, IProgressMonitor monitor) {
        return analyze(sources, unitName, classpath, targetJava, -1, 0, budget, monitor);
    }

    /** Return the first source-proved proposal whose caller or helper intersects the
     * half-open selection (zero length denotes a cursor). Offset {@code -1}, length
     * {@code 0} keeps whole-file first-candidate behavior. Filtering happens before
     * input/ownership proof and replay; rejected pairs never receive a fresh budget.
     */
    public static Optional<Proposal> analyze(Map<String, String> sources, String unitName,
            List<String> classpath, int targetJava, int selectionOffset, int selectionLength,
            OptimizationBudget budget, IProgressMonitor monitor) {
        String source = sources.get(unitName);
        if (source == null) throw new IllegalArgumentException("REUSE_UNIT_MISSING"); //$NON-NLS-1$
        require(selectionOffset >= -1 && selectionLength >= 0 && (selectionOffset != -1 || selectionLength == 0)
            && selectionOffset <= source.length() && (selectionOffset < 0 || (long) selectionOffset + selectionLength <= source.length()),
            "REUSE_SELECTION_RANGE"); //$NON-NLS-1$
        var work = new JavaValueSourceSummary.Work(budget.maximumWork(),
                java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(budget.timeoutMillis()),
                () -> monitor != null && monitor.isCanceled(), System::nanoTime);
        var boundedMonitor = new org.eclipse.core.runtime.NullProgressMonitor() {
            @Override public boolean isCanceled() { return work.isCancelled(); }
        };
        work.charge(source.length());
        Path root = null;
        try {
            root = Files.createTempDirectory("math-effect-source-"); //$NON-NLS-1$
            for (var entry : sources.entrySet()) {
                Path relative = Path.of(entry.getKey());
                require(!relative.isAbsolute() && relative.normalize().equals(relative)
                        && !entry.getKey().startsWith(".."), "REUSE_SOURCE_PATH"); //$NON-NLS-1$ //$NON-NLS-2$
                work.charge(entry.getValue().length());
                Path file = root.resolve(relative);
                Path parent = file.getParent();
                if (parent == null) throw new IllegalArgumentException("REUSE_SOURCE_PATH"); //$NON-NLS-1$
                Files.createDirectories(parent);
                Files.writeString(file, entry.getValue());
            }
            var ast = parse(source, unitName, root, classpath, targetJava, boundedMonitor);
            var helpers = new ArrayList<Helper>();
            ast.accept(new ASTVisitor() {
                @Override public void preVisit(ASTNode node) { work.charge(1); }
                @Override public boolean visit(MethodDeclaration method) {
                    try { helpers.add(helper(method, work)); } catch (IllegalArgumentException unavailable) { /* closed admission */ }
                    return false;
                }
            });
            for (var helper : helpers) {
                work.check();
                var calls = calls(ast, helper, work);
                for (int i = 0; i < calls.size(); i++) for (int j = i + 1; j < calls.size(); j++) {
                    work.charge(1);
                    try {
                        var first = calls.get(i); var later = calls.get(j);
                        require(first.block() == later.block(), "REUSE_CONTROL_FLOW"); //$NON-NLS-1$
                        var caller = (MethodDeclaration) first.block().getParent();
                        var selections = List.of(Span.of(caller), Span.of(helper.method()));
                        work.charge(selections.size());
                        if (selectionOffset >= 0 && selections.stream().noneMatch(span -> span.selected(selectionOffset, selectionLength))) continue;
                        var firstInputs = inputs(first, helper, later.call().getStartPosition(), work);
                        var secondInputs = inputs(later, helper, later.call().getStartPosition(), work);
                        require(firstInputs.equals(secondInputs), "REUSE_INPUT_VERSION"); //$NON-NLS-1$
                        owned(first.result(), first.block(), first.call().getStartPosition() + first.call().getLength(),
                                later.call().getStartPosition(), Set.of(), work);
                        var sourceEvents = events(helper, firstInputs);
                        long allowance = work.remaining() / 3;
                        require(allowance > 0, "REUSE_WORK_LIMIT"); //$NON-NLS-1$
                        var checked = EffectPreservingReuseSdk.search(sourceEvents,
                                work.remainingTime(new OptimizationBudget(allowance, budget.maximumStates(), 2,
                                        budget.timeoutMillis())), work.token());
                        work.charge(checked.work());
                        var proof = checked.value().orElseThrow(() -> new IllegalArgumentException(checked.reason()));
                        require(proof.reusedComputations() == 1, "REUSE_NO_VALUE_PROOF"); //$NON-NLS-1$
                        var edits = emit(source, helper, first, later, ast, work);
                        String generated = apply(source, edits);
                        work.charge(generated.length());
                        replay(helper, parse(generated, unitName, root, classpath, targetJava, boundedMonitor), ast, work);
                        var replacements = new HashMap<>(sources); replacements.put(unitName, generated);
                        String helperName = freshName(ast, helper.method().getName() + "Shared", work); //$NON-NLS-1$
                        var oldTarget = symbol(helper.method().resolveBinding());
                        var parameters = new ArrayList<>(oldTarget.parameters()); parameters.add("byte[]"); //$NON-NLS-1$
                        var newTarget = new JavaStructuralRewritePlan.Method(oldTarget.owner(), helperName, parameters, "byte[]"); //$NON-NLS-1$
                        long count = calls.stream().filter(c -> c.block().getParent() == caller).count();
                        var expected = List.of(new JavaStructuralRewritePlan.Invocation(symbol(caller.resolveBinding()), oldTarget,
                                Math.toIntExact(count), Math.toIntExact(count - 1)),
                                new JavaStructuralRewritePlan.Invocation(symbol(caller.resolveBinding()), newTarget, 0, 1));
                        // Arithmetic/purity is established above; the structural verifier independently resolves
                        // all actual emitted calls and retains the complete external surface.
                        var plan = JavaStructuralRewritePlan.verify(sources, replacements, classpath, targetJava,
                                expected, boundedMonitor, work::charge);
                        work.check();
                        return Optional.of(new Proposal(plan, proof, work, selections,
                                numericKinds(helper, work)));
                    } catch (IllegalArgumentException unavailable) { work.check(); }
                }
            }
            work.check(); return Optional.empty();
        } catch (IOException unavailable) { throw new java.io.UncheckedIOException(unavailable); }
        finally {
            if (root != null) try (var files = Files.walk(root)) {
                for (Path file : files.sorted(Comparator.reverseOrder()).toList()) Files.delete(file);
            } catch (IOException failure) { throw new java.io.UncheckedIOException(failure); }
        }
    }

    private static Set<NumericKind> numericKinds(Helper helper, JavaValueSourceSummary.Work work) {
        var kinds = java.util.EnumSet.of(NumericKind.INT);
        var visitor = new ASTVisitor() {
            @Override public void preVisit(ASTNode node) {
                work.charge(1);
                if (node instanceof Expression expression)
                    JavaOperationRegistry.kind(expression.resolveTypeBinding()).ifPresent(kinds::add);
                if (node instanceof PrimitiveType type)
                    JavaOperationRegistry.kind(type.resolveBinding()).ifPresent(kinds::add);
            }
        };
        for (var statement : helper.computation()) statement.accept(visitor);
        return Set.copyOf(kinds);
    }

    private static Helper helper(MethodDeclaration method, JavaValueSourceSummary.Work work) {
        require(method.getParent() instanceof TypeDeclaration && method.getBody() != null
                && Modifier.isPrivate(method.getModifiers()) && Modifier.isStatic(method.getModifiers())
                && !Modifier.isSynchronized(method.getModifiers()) && method.resolveBinding() != null
                && bytes(method.resolveBinding().getReturnType()) && method.typeParameters().isEmpty()
                && !method.isVarargs(), "REUSE_HELPER_SHAPE"); //$NON-NLS-1$
        var parameters = new HashSet<String>();
        for (Object item : method.parameters()) {
            var parameter = (SingleVariableDeclaration) item;
            require(parameter.resolveBinding() != null && bytes(parameter.resolveBinding().getType()), "REUSE_PARAMETER"); //$NON-NLS-1$
            parameters.add(key(parameter.resolveBinding()));
        }
        require(!parameters.isEmpty(), "REUSE_PARAMETER"); //$NON-NLS-1$
        List<?> statements = method.getBody().statements();
        require(statements.size() >= 4 && statements.getFirst() instanceof VariableDeclarationStatement, "REUSE_BODY"); //$NON-NLS-1$
        var declaration = (VariableDeclarationStatement) statements.getFirst();
        require(declaration.fragments().size() == 1, "REUSE_RESULT_DECLARATION"); //$NON-NLS-1$
        var output = (VariableDeclarationFragment) declaration.fragments().getFirst();
        require(output.resolveBinding() != null && bytes(output.resolveBinding().getType())
                && output.getInitializer() instanceof ArrayCreation, "REUSE_RESULT_ALLOCATION"); //$NON-NLS-1$
        var array = (ArrayCreation) output.getInitializer();
        require(array.getInitializer() == null && array.dimensions().size() == 1
                && ((Expression) array.dimensions().getFirst()).resolveConstantExpressionValue() instanceof Integer length
                && length > 0 && length <= 1_048_576, "REUSE_RESULT_LENGTH"); //$NON-NLS-1$
        require(statements.getLast() instanceof ReturnStatement returned
                && variable(returned.getExpression(), output.resolveBinding()), "REUSE_RESULT_RETURN"); //$NON-NLS-1$
        var effects = new ArrayList<Statement>();
        int start = 1;
        while (start < statements.size() - 1 && statements.get(start) instanceof ExpressionStatement expression
                && expression.getExpression() instanceof MethodInvocation call && call.arguments().isEmpty()
                && directStatic(call)) {
            frameIndependent(call, (CompilationUnit) method.getRoot(), method.resolveBinding().getDeclaringClass(),
                    new HashSet<>(), new HashSet<>(), work);
            effects.add(expression); start++;
        }
        require(!effects.isEmpty() && start < statements.size() - 1, "REUSE_EFFECT_PREFIX"); //$NON-NLS-1$
        var computation = new ArrayList<Statement>();
        for (int i = start; i < statements.size() - 1; i++) {
            var statement = (Statement) statements.get(i);
            pure(statement, output.resolveBinding(), parameters, work); computation.add(statement);
        }
        return new Helper(method, output, effects, computation, Set.copyOf(parameters));
    }

    /** A retained check may change ordinary state or throw. It must not derive its behavior from
     * the new helper's stack frame, including through an unresolved callback or class initializer. */
    private static void frameIndependent(MethodInvocation call, CompilationUnit unit, ITypeBinding owner,
            Set<String> active, Set<String> checked, JavaValueSourceSummary.Work work) {
        work.charge(1);
        var binding = call.resolveMethodBinding();
        require(directStatic(call) && binding.getDeclaringClass().isEqualTo(owner), "REUSE_OPAQUE_CHECK"); //$NON-NLS-1$
        String identity = binding.getMethodDeclaration().getKey();
        if (checked.contains(identity)) return;
        require(active.add(identity), "REUSE_RECURSIVE_CHECK"); //$NON-NLS-1$
        var declaration = unit.findDeclaringNode(binding.getMethodDeclaration());
        require(declaration instanceof MethodDeclaration method && method.getBody() != null
                && !Modifier.isNative(method.getModifiers()), "REUSE_CHECK_SOURCE"); //$NON-NLS-1$
        ((MethodDeclaration) declaration).getBody().accept(new ASTVisitor() {
            @Override public void preVisit(ASTNode node) {
                work.charge(1);
                require(!(node instanceof LambdaExpression || node instanceof AnonymousClassDeclaration
                        || node instanceof MethodReference || node instanceof TypeDeclarationStatement
                        || node instanceof SuperMethodInvocation || node instanceof SynchronizedStatement),
                        "REUSE_CHECK_FRAME_OBSERVER"); //$NON-NLS-1$
            }
            @Override public boolean visit(MethodInvocation nested) {
                frameIndependent(nested, unit, owner, active, checked, work); return true;
            }
            @Override public boolean visit(ClassInstanceCreation creation) {
                var type = creation.resolveTypeBinding();
                require(type != null && Set.of("java.lang.IllegalArgumentException", "java.lang.IllegalStateException", //$NON-NLS-1$ //$NON-NLS-2$
                        "java.lang.RuntimeException").contains(type.getQualifiedName()) //$NON-NLS-1$
                        && creation.arguments().size() <= 1 && creation.getAnonymousClassDeclaration() == null
                        && (creation.arguments().isEmpty() || ((Expression) creation.arguments().getFirst()).resolveTypeBinding()
                            .getQualifiedName().equals("java.lang.String")), "REUSE_CHECK_CONSTRUCTOR"); //$NON-NLS-1$ //$NON-NLS-2$
                return true;
            }
            @Override public boolean visit(SimpleName name) {
                if (name.resolveBinding() instanceof IVariableBinding field) {
                    require(field.getType().isPrimitive()
                            || field.getType().getQualifiedName().equals("java.lang.String"), //$NON-NLS-1$
                            "REUSE_CHECK_IMPLICIT_DISPATCH"); //$NON-NLS-1$
                    if (field.isField())
                        require(field.getConstantValue() != null || arrayLength(name)
                                || field.getDeclaringClass() != null && field.getDeclaringClass().isEqualTo(owner),
                                "REUSE_CHECK_CLASS_INITIALIZATION"); //$NON-NLS-1$
                }
                return true;
            }
        });
        active.remove(identity); checked.add(identity);
    }

    private static void pure(ASTNode root, IVariableBinding output, Set<String> parameters,
            JavaValueSourceSummary.Work work) {
        root.accept(new ASTVisitor() {
            @Override public void preVisit(ASTNode node) {
                work.charge(1);
                require(!(node instanceof MethodInvocation || node instanceof SuperMethodInvocation
                        || node instanceof ClassInstanceCreation || node instanceof LambdaExpression
                        || node instanceof MethodReference || node instanceof ArrayCreation
                        || node instanceof TypeDeclarationStatement || node instanceof ThrowStatement
                        || node instanceof TryStatement || node instanceof SynchronizedStatement
                        || node instanceof ReturnStatement || node instanceof ThisExpression), "REUSE_OPAQUE_SUFFIX"); //$NON-NLS-1$
            }
            @Override public boolean visit(SimpleName name) {
                if (!(name.resolveBinding() instanceof IVariableBinding value)) return true;
                if (value.isField()) require(value.getConstantValue() != null || arrayLength(name), "REUSE_MUTABLE_STATE"); //$NON-NLS-1$
                if (value.getType().isArray()) {
                    require(key(value).equals(key(output)) || parameters.contains(key(value)), "REUSE_ARRAY_ALIAS"); //$NON-NLS-1$
                    require(arrayRead(name), "REUSE_ARRAY_IDENTITY_OR_ESCAPE"); //$NON-NLS-1$
                }
                return true;
            }
            @Override public boolean visit(Assignment assignment) {
                Expression left = assignment.getLeftHandSide();
                if (left instanceof ArrayAccess access)
                    require(variable(access.getArray(), output), "REUSE_INPUT_WRITE"); //$NON-NLS-1$
                else require(left instanceof SimpleName name && name.resolveBinding() instanceof IVariableBinding value
                        && !value.isField() && value.getType().isPrimitive(), "REUSE_EXTERNAL_WRITE"); //$NON-NLS-1$
                return true;
            }
            @Override public boolean visit(PostfixExpression expression) { mutable(expression.getOperand()); return true; }
            @Override public boolean visit(PrefixExpression expression) {
                if (expression.getOperator() == PrefixExpression.Operator.INCREMENT
                        || expression.getOperator() == PrefixExpression.Operator.DECREMENT) mutable(expression.getOperand());
                return true;
            }
            private void mutable(Expression expression) {
                require(expression instanceof SimpleName name && name.resolveBinding() instanceof IVariableBinding value
                        && !value.isField() && value.getType().isPrimitive(), "REUSE_EXTERNAL_INCREMENT"); //$NON-NLS-1$
            }
            @Override public boolean visit(VariableDeclarationFragment fragment) {
                require(fragment.resolveBinding() != null && fragment.resolveBinding().getType().isPrimitive(), "REUSE_LOCAL_ALIAS"); //$NON-NLS-1$
                return true;
            }
        });
    }

    private static List<Call> calls(CompilationUnit ast, Helper helper, JavaValueSourceSummary.Work work) {
        var calls = new ArrayList<Call>(); String target = helper.method().resolveBinding().getKey();
        ast.accept(new ASTVisitor() {
            @Override public void preVisit(ASTNode node) { work.charge(1); }
            @Override public boolean visit(MethodInvocation call) {
                if (call.resolveMethodBinding() != null && call.resolveMethodBinding().getKey().equals(target)
                        && directStatic(call) && call.getParent() instanceof VariableDeclarationFragment result
                        && result.getParent() instanceof VariableDeclarationStatement declaration
                        && declaration.fragments().size() == 1 && declaration.getParent() instanceof Block block
                        && block.getParent() instanceof MethodDeclaration) calls.add(new Call(call, result, block));
                return true;
            }
        });
        return calls;
    }

    private static List<String> inputs(Call call, Helper helper, int until, JavaValueSourceSummary.Work work) {
        var inputs = new ArrayList<String>();
        for (Object item : call.call().arguments()) {
            var argument = (Expression) item;
            if (argument instanceof SimpleName name && name.resolveBinding() instanceof IVariableBinding binding && !binding.isField()) {
                var declaration = call.call().getRoot();
                ASTNode found = ((CompilationUnit) declaration).findDeclaringNode(binding);
                require(found instanceof VariableDeclarationFragment, "REUSE_NONLOCAL_INPUT"); //$NON-NLS-1$
                owned((VariableDeclarationFragment) found, call.block(), call.call().getStartPosition(), until,
                        Set.of(helper.method().resolveBinding().getKey()), work);
                inputs.add(key(binding));
            } else if (argument instanceof ArrayCreation array && array.getInitializer() != null) {
                var values = new ArrayList<Integer>();
                for (Object element : array.getInitializer().expressions()) {
                    Object value = ((Expression) element).resolveConstantExpressionValue();
                    require(value instanceof Number, "REUSE_NONCONSTANT_INPUT"); //$NON-NLS-1$
                    values.add(((Number) value).intValue() & 255);
                }
                inputs.add("literal:" + values); //$NON-NLS-1$
            } else throw new IllegalArgumentException("REUSE_INPUT_SHAPE"); //$NON-NLS-1$
        }
        return inputs;
    }

    private static void owned(VariableDeclarationFragment definition, Block block, int from, int until,
            Set<String> helpers, JavaValueSourceSummary.Work work) {
        var binding = definition.resolveBinding();
        require(binding != null && bytes(binding.getType()) && definition.getParent().getParent() == block,
                "REUSE_UNOWNED_ARRAY"); //$NON-NLS-1$
        require(definition.getInitializer() instanceof ArrayCreation || definition.getInitializer() instanceof ArrayInitializer
                || helpers.isEmpty() && definition.getInitializer() instanceof MethodInvocation, "REUSE_BORROWED_ARRAY"); //$NON-NLS-1$
        block.accept(new ASTVisitor() {
            @Override public void preVisit(ASTNode node) { work.charge(1); }
            @Override public boolean visit(SimpleName name) {
                if (name.isDeclaration() || name.getStartPosition() > until || !variable(name, binding)) return true;
                for (ASTNode owner = name.getParent(); owner != block; owner = owner.getParent())
                    require(!(owner instanceof LambdaExpression || owner instanceof AnonymousClassDeclaration
                            || owner instanceof TypeDeclarationStatement), "REUSE_CAPTURED_ARRAY"); //$NON-NLS-1$
                if (name.getParent() instanceof MethodInvocation call && call.arguments().contains(name)
                        && call.resolveMethodBinding() != null && helpers.contains(call.resolveMethodBinding().getKey())) return true;
                require(arrayRead(name), "REUSE_INPUT_ESCAPE"); //$NON-NLS-1$
                if (name.getParent() instanceof ArrayAccess access && access.getStartPosition() >= from) {
                    ASTNode target = access;
                    while (target.getParent() instanceof ParenthesizedExpression) target = target.getParent();
                    ASTNode parent = target.getParent();
                    require(!(parent instanceof Assignment assignment && assignment.getLeftHandSide() == target)
                            && !(parent instanceof PostfixExpression) && !(parent instanceof PrefixExpression prefix
                            && (prefix.getOperator() == PrefixExpression.Operator.INCREMENT
                            || prefix.getOperator() == PrefixExpression.Operator.DECREMENT)), "REUSE_INPUT_CHANGED"); //$NON-NLS-1$
                }
                return true;
            }
        });
    }

    private static Program events(Helper helper, List<String> inputs) {
        var events = new ArrayList<Event>(); var first = new ArrayList<String>(); var second = new ArrayList<String>();
        for (int i = 0; i < inputs.size(); i++) { first.add("a" + i); events.add(new Snapshot("a" + i, inputs.get(i))); } //$NON-NLS-1$ //$NON-NLS-2$
        for (int i = 0; i < helper.effects().size(); i++) events.add(new Effect("first-policy-" + i, List.of())); //$NON-NLS-1$
        String operation = JavaComputationTask.hash(helper.computation().toString());
        events.add(new Compute("first-result", operation, first)); //$NON-NLS-1$
        for (int i = 0; i < inputs.size(); i++) { second.add("b" + i); events.add(new Snapshot("b" + i, inputs.get(i))); } //$NON-NLS-1$ //$NON-NLS-2$
        for (int i = 0; i < helper.effects().size(); i++) events.add(new Effect("second-policy-" + i, List.of())); //$NON-NLS-1$
        events.add(new Compute("second-result", operation, second)); //$NON-NLS-1$
        return new Program(events);
    }

    private static List<Edit> emit(String source, Helper helper, Call first, Call later, CompilationUnit ast,
            JavaValueSourceSummary.Work work) {
        var method = helper.method();
        String name = freshName(ast, method.getName() + "Shared", work); //$NON-NLS-1$
        String cached = freshName(ast, "mathPreviousResult", work); //$NON-NLS-1$
        String output = helper.result().getName().getIdentifier();
        var parameterText = new ArrayList<String>();
        for (Object parameter : method.parameters()) parameterText.add(parameter.toString());
        String parameters = String.join(", ", parameterText); //$NON-NLS-1$
        String prefix = text(source, helper.result().getParent()) + "\n" //$NON-NLS-1$
                + String.join("\n", helper.effects().stream().map(node -> text(source, node)).toList()); //$NON-NLS-1$
        String compute = String.join("\n", helper.computation().stream().map(node -> text(source, node)).toList()); //$NON-NLS-1$
        String generated = "\nprivate static byte[] " + name + "(" + parameters + ", byte[] " + cached + ") {\n" + prefix //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
                + "\nif (" + cached + " == null) {\n" + compute + "\n} else {\nSystem.arraycopy(" + cached + ", 0, " + output //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
                + ", 0, " + output + ".length);\n}\nreturn " + output + ";\n}\n"; //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
        String originalCall = text(source, later.call());
        int position = later.call().getName().getStartPosition() - later.call().getStartPosition();
        String newCall = originalCall.substring(0, position) + name + originalCall.substring(position + method.getName().getLength());
        newCall = newCall.substring(0, newCall.length() - 1) + ", " + first.result().getName() + ")"; //$NON-NLS-1$ //$NON-NLS-2$
        return List.of(new Edit(method.getStartPosition() + method.getLength(), 0, generated),
                new Edit(later.call().getStartPosition(), later.call().getLength(), newCall));
    }
    private static String freshName(CompilationUnit ast, String base, JavaValueSourceSummary.Work work) {
        var names = new HashSet<String>(); ast.accept(new ASTVisitor() {
            @Override public void preVisit(ASTNode node) { work.charge(1); }
            @Override public boolean visit(SimpleName node) { names.add(node.getIdentifier()); return true; }
        });
        while (names.contains(base)) base += "_"; //$NON-NLS-1$
        return base;
    }
    private static void replay(Helper source, CompilationUnit generated, CompilationUnit original,
            JavaValueSourceSummary.Work work) {
        String name = freshName(original, source.method().getName() + "Shared", work); //$NON-NLS-1$
        var matches = new ArrayList<MethodDeclaration>();
        generated.accept(new ASTVisitor() {
            @Override public void preVisit(ASTNode node) { work.charge(1); }
            @Override public boolean visit(MethodDeclaration method) {
                if (method.getName().getIdentifier().equals(name)) matches.add(method);
                return true;
            }
        });
        require(matches.size() == 1, "REUSE_REPLAY_HELPER"); //$NON-NLS-1$
        var method = matches.getFirst();
        require(method.getBody() != null && method.parameters().size() == source.method().parameters().size() + 1,
                "REUSE_REPLAY_PARAMETERS"); //$NON-NLS-1$
        var matcher = new ASTMatcher();
        for (int i = 0; i < source.method().parameters().size(); i++)
            require(((ASTNode) source.method().parameters().get(i)).subtreeMatch(matcher, method.parameters().get(i)),
                    "REUSE_REPLAY_PARAMETER_BINDING"); //$NON-NLS-1$
        var cached = (SingleVariableDeclaration) method.parameters().getLast();
        List<?> statements = method.getBody().statements();
        require(statements.size() == source.effects().size() + 3
                && source.result().getParent().subtreeMatch(matcher, statements.getFirst()), "REUSE_REPLAY_ALLOCATION"); //$NON-NLS-1$
        for (int i = 0; i < source.effects().size(); i++) {
            require(source.effects().get(i).subtreeMatch(matcher, statements.get(i + 1)), "REUSE_REPLAY_EFFECT_ORDER"); //$NON-NLS-1$
            var before = (MethodInvocation) ((ExpressionStatement) source.effects().get(i)).getExpression();
            var after = (MethodInvocation) ((ExpressionStatement) statements.get(i + 1)).getExpression();
            require(before.resolveMethodBinding().getKey().equals(after.resolveMethodBinding().getKey()),
                    "REUSE_REPLAY_EFFECT_BINDING"); //$NON-NLS-1$
        }
        require(statements.get(statements.size() - 2) instanceof IfStatement, "REUSE_REPLAY_COPY_BRANCH"); //$NON-NLS-1$
        var conditional = (IfStatement) statements.get(statements.size() - 2);
        require(conditional.getExpression() instanceof InfixExpression condition
                && condition.getOperator() == InfixExpression.Operator.EQUALS && condition.extendedOperands().isEmpty()
                && variable(condition.getLeftOperand(), cached.resolveBinding()) && condition.getRightOperand() instanceof NullLiteral
                && conditional.getThenStatement() instanceof Block && conditional.getElseStatement() instanceof Block,
                "REUSE_REPLAY_FALLBACK_GUARD"); //$NON-NLS-1$
        var fallback = (Block) conditional.getThenStatement();
        require(fallback.statements().size() == source.computation().size(), "REUSE_REPLAY_FALLBACK_COUNT"); //$NON-NLS-1$
        for (int i = 0; i < source.computation().size(); i++)
            require(source.computation().get(i).subtreeMatch(matcher, fallback.statements().get(i)), "REUSE_REPLAY_FALLBACK"); //$NON-NLS-1$
        var copy = (Block) conditional.getElseStatement();
        require(copy.statements().size() == 1 && copy.statements().getFirst() instanceof ExpressionStatement expression
                && expression.getExpression() instanceof MethodInvocation, "REUSE_REPLAY_COPY"); //$NON-NLS-1$
        var call = (MethodInvocation) ((ExpressionStatement) copy.statements().getFirst()).getExpression();
        require(call.resolveMethodBinding() != null && call.resolveMethodBinding().getDeclaringClass().getQualifiedName().equals("java.lang.System") //$NON-NLS-1$
                && call.getName().getIdentifier().equals("arraycopy") && call.arguments().size() == 5 //$NON-NLS-1$
                && variable((Expression) call.arguments().getFirst(), cached.resolveBinding())
                && Integer.valueOf(0).equals(((Expression) call.arguments().get(1)).resolveConstantExpressionValue())
                && Integer.valueOf(0).equals(((Expression) call.arguments().get(3)).resolveConstantExpressionValue()), "REUSE_REPLAY_COPY_BINDING"); //$NON-NLS-1$
        var output = (VariableDeclarationFragment) ((VariableDeclarationStatement) statements.getFirst()).fragments().getFirst();
        require(variable((Expression) call.arguments().get(2), output.resolveBinding())
                && call.arguments().getLast() instanceof QualifiedName length && length.getName().getIdentifier().equals("length") //$NON-NLS-1$
                && variable(length.getQualifier(), output.resolveBinding()) && statements.getLast() instanceof ReturnStatement returned
                && variable(returned.getExpression(), output.resolveBinding()), "REUSE_REPLAY_FRESH_RESULT"); //$NON-NLS-1$
    }
    private static CompilationUnit parse(String source, String name, Path root, List<String> classpath,
            int target, IProgressMonitor monitor) {
        var parser = ASTParser.newParser(AST.getJLSLatest());
        var options = new HashMap<String, String>();
        JavaCore.setComplianceOptions(target == 8 ? "1.8" : Integer.toString(target), options); //$NON-NLS-1$
        parser.setCompilerOptions(options); parser.setSource(source.toCharArray()); parser.setUnitName(name);
        parser.setResolveBindings(true); parser.setEnvironment(classpath.toArray(String[]::new),
                new String[] { root.toString() }, new String[] { "UTF-8" }, true); //$NON-NLS-1$
        var ast = (CompilationUnit) parser.createAST(monitor);
        require(Arrays.stream(ast.getProblems()).noneMatch(problem -> problem.isError()), "REUSE_SOURCE_ERRORS"); //$NON-NLS-1$
        return ast;
    }
    private static String apply(String source, List<Edit> edits) {
        var result = new StringBuilder(source);
        for (var edit : edits.stream().sorted(Comparator.comparingInt(Edit::offset).reversed()).toList())
            result.replace(edit.offset(), edit.offset() + edit.length(), edit.text());
        return result.toString();
    }
    private static boolean arrayRead(SimpleName name) {
        return name.getParent() instanceof ArrayAccess access && access.getArray() == name
                || name.getParent() instanceof QualifiedName qualified && qualified.getQualifier() == name
                && qualified.getName().getIdentifier().equals("length"); //$NON-NLS-1$
    }
    private static boolean arrayLength(SimpleName name) {
        return name.getParent() instanceof QualifiedName qualified && qualified.getName() == name
                && name.getIdentifier().equals("length") && qualified.getQualifier().resolveTypeBinding() != null //$NON-NLS-1$
                && qualified.getQualifier().resolveTypeBinding().isArray();
    }
    private static boolean directStatic(MethodInvocation call) {
        var binding = call.resolveMethodBinding();
        return binding != null && !binding.isRecovered() && Modifier.isStatic(binding.getModifiers())
                && (call.getExpression() == null || call.getExpression() instanceof Name name
                && name.resolveBinding() instanceof ITypeBinding);
    }
    private static boolean variable(Expression expression, IVariableBinding expected) {
        return expression instanceof SimpleName name && name.resolveBinding() instanceof IVariableBinding actual
                && key(actual).equals(key(expected));
    }
    private static String key(IVariableBinding value) { return value.getVariableDeclaration().getKey(); }
    private static boolean bytes(ITypeBinding type) {
        return type != null && type.isArray() && type.getDimensions() == 1 && type.getElementType().getName().equals("byte"); //$NON-NLS-1$
    }
    private static String text(String source, ASTNode node) { return source.substring(node.getStartPosition(), node.getStartPosition() + node.getLength()); }
    private static JavaStructuralRewritePlan.Method symbol(IMethodBinding method) {
        return new JavaStructuralRewritePlan.Method(method.getDeclaringClass().getQualifiedName(), method.getName(),
                Arrays.stream(method.getParameterTypes()).map(ITypeBinding::getQualifiedName).toList(), method.getReturnType().getQualifiedName());
    }
    private static void require(boolean valid, String reason) { if (!valid) throw new IllegalArgumentException(reason); }
}
