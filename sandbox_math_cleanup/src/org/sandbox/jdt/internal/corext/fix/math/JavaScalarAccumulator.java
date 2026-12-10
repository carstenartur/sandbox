/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.internal.corext.fix.math;

import static org.sandbox.jdt.internal.corext.fix.math.JavaAccumulatorAccess.*;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.NullProgressMonitor;
import org.eclipse.core.runtime.ProgressMonitorWrapper;
import org.eclipse.jdt.core.JavaCore;
import org.eclipse.jdt.core.dom.*;
import de.regelsuche.math.algorithms.certificates.CertificateWork;
import de.regelsuche.math.algorithms.iteration.IterationLimits;
import de.regelsuche.math.algorithms.planning.OrderedScalarReduction;
import de.regelsuche.sdk.optimization.OptimizationBudget;
import de.regelsuche.sdk.optimization.OrderedScalarReductionSdk;

/** Conditional, source-proved scalarization with complete bounds/alias guards and the untouched original fallback. */
public final class JavaScalarAccumulator {
    private JavaScalarAccumulator() { }

    /**
     * This additional contract is never implied by ordinary mathematical mode. The caller grants
     * STABLE_INPUTS_AND_BOUNDS (including all input/output reference bindings), exclusive access
     * to output, and ALLOCATION_FAILURES_UNOBSERVABLE. The source consumer independently proves
     * NO_OTHER_OBSERVABLE_EFFECTS and emits TOTAL_BOUNDED_ACCESSES and output/input disjointness
     * guards, completing EXCLUSIVE_DISJOINT_OUTPUT. These are all five SDK obligations.
     * Exceptions and partial output are not waived: non-total, aliased or overridden cases must
     * execute the original region unchanged. The enum alone cannot validate a source candidate.
     */
    public enum CallerContract {
        UNSPECIFIED,
        /** Inputs and all input/output reference bindings stay stable; output is exclusive; sufficient heap. */
        STABLE_INPUTS_EXCLUSIVE_OUTPUT
    }
    public record Analysis(Optional<Proposal> proposal, String reason, long work) { }
    public static final class Proposal {
        private final JavaStructuralRewritePlan sources;
        private final OrderedScalarReduction.Verified schedule;
        private Proposal(JavaStructuralRewritePlan sources, OrderedScalarReduction.Verified schedule) {
            this.sources = sources; this.schedule = schedule;
        }
        public JavaStructuralRewritePlan sources() { return sources; }
        public OrderedScalarReduction.Verified schedule() { return schedule; }
        public CallerContract callerContract() { return CallerContract.STABLE_INPUTS_EXCLUSIVE_OUTPUT; }
    }

    public static Analysis analyze(Map<String, String> sources, String unit, List<String> classpath, int targetJava,
            OptimizationBudget budget, IProgressMonitor monitor) {
        return analyze(sources, unit, classpath, targetJava, budget, CallerContract.UNSPECIFIED, monitor);
    }

    public static Analysis analyze(Map<String, String> sources, String unit, List<String> classpath, int targetJava,
            OptimizationBudget budget, CallerContract contract, IProgressMonitor monitor) {
        if (contract != CallerContract.STABLE_INPUTS_EXCLUSIVE_OUTPUT)
            return new Analysis(Optional.empty(), "STABLE_INPUTS_EXCLUSIVE_OUTPUT_CONTRACT_REQUIRED", 0); //$NON-NLS-1$
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(budget.timeoutMillis());
        IProgressMonitor bounded = new ProgressMonitorWrapper(monitor == null ? new NullProgressMonitor() : monitor) {
            @Override public boolean isCanceled() { return super.isCanceled() || Thread.currentThread().isInterrupted() || System.nanoTime() - deadline >= 0; }
        };
        var work = new CertificateWork(new IterationLimits(budget.maximumWork(), budget.maximumStates(), budget.timeoutMillis()), bounded::isCanceled);
        try {
            require(sources.size() <= 32 && sources.containsKey(unit));
            long characters = 0;
            for (String source : sources.values()) { characters += source.length(); work.charge(source.length()); }
            require(characters <= 1_000_000);
            var before = Map.copyOf(sources);
            var parsed = parse(before, classpath, targetJava, bounded, work);
            var access = new JavaAccumulatorAccess(work);
            for (var ast : parsed.values()) access.inspect(ast);
            CompilationUnit selected = parsed.get(unit); if (selected == null) throw unavailable();
            var methods = new ArrayList<MethodDeclaration>();
            selected.accept(new ASTVisitor() {
                @Override public boolean visit(MethodDeclaration method) { methods.add(method); return false; }
            });
            for (var method : methods) {
                if (method.getBody() == null) continue;
                for (Object statement : method.getBody().statements()) if (statement instanceof VariableDeclarationStatement declaration) {
                    work.charge(1);
                    try {
                        Region region = region(method, declaration, access);
                        var limits = work.remainingLimits();
                        var request = new OptimizationBudget(limits.maximumWork(), limits.maximumTerms(), 1, limits.timeoutMillis());
                        var model = new OrderedScalarReduction.Reduction(region.kind(), region.lanes(),
                            List.of(OrderedScalarReduction.Axis.TERM, OrderedScalarReduction.Axis.BLOCK), OrderedScalarReduction.Storage.PRIVATE_ARRAY);
                        var result = OrderedScalarReductionSdk.search(model, request, bounded::isCanceled);
                        work.chargeCompleted(result.work());
                        var proof = result.verified().orElseThrow(() -> new CertificateWork.Stop(result.reason()));
                        String source = before.get(unit);
                        String replacement = emit(region, source, access);
                        var after = new HashMap<>(before);
                        after.put(unit, source.substring(0, region.start()) + replacement + source.substring(region.end()));
                        var changed = parse(after, classpath, targetJava, bounded, work).get(unit);
                        var expected = calls(method, changed, work);
                        var plan = JavaStructuralRewritePlan.verify(before, after, classpath, targetJava, expected, bounded, work::charge);
                        work.charge(0);
                        return new Analysis(Optional.of(new Proposal(plan, proof)), "CONDITIONAL_ORDERED_SCALAR_REDUCTION", work.used()); //$NON-NLS-1$
                    } catch (IllegalArgumentException rejected) { /* Another private accumulator can still qualify. */ }
                }
            }
            return new Analysis(Optional.empty(), "NO_PROVED_SCALAR_ACCUMULATOR", work.used()); //$NON-NLS-1$
        } catch (CertificateWork.Stop stop) {
            return new Analysis(Optional.empty(), stop.getMessage(), work.used());
        } catch (org.eclipse.core.runtime.OperationCanceledException cancelled) {
            return new Analysis(Optional.empty(), "CANCELLED_OR_TIME_LIMIT", work.used()); //$NON-NLS-1$
        } catch (IllegalArgumentException rejected) {
            return new Analysis(Optional.empty(), rejected.getMessage(), work.used());
        }
    }

    private record Loop(ForStatement statement, IVariableBinding variable, Expression bound, int step) { }
    private record Row(VariableDeclarationStatement declaration, VariableDeclarationFragment variable, int required) { }
    private record Region(MethodDeclaration method, VariableDeclarationStatement declaration, IVariableBinding accumulator,
            OrderedScalarReduction.Scalar kind, int cells, int lanes, Loop terms, Loop columns, List<Row> rows,
            VariableDeclarationStatement output, VariableDeclarationFragment outputVariable, Loop finalizer,
            Assignment store, List<Assignment> updates, int start, int end) { }

    private static Region region(MethodDeclaration method, VariableDeclarationStatement declaration, JavaAccumulatorAccess access) {
        require(declaration.fragments().size() == 1 && declaration.getType() instanceof ArrayType);
        var variable = (VariableDeclarationFragment) declaration.fragments().getFirst();
        var binding = variable.resolveBinding(); if (binding == null || binding.isField()) throw unavailable();
        require(variable.getInitializer() instanceof ArrayCreation);
        var allocation = (ArrayCreation) variable.getInitializer();
        require(allocation.dimensions().size() == 1 && allocation.getInitializer() == null);
        int cells = constant((Expression) allocation.dimensions().getFirst(), access.work); require(cells > 0 && cells <= 4096);
        var type = binding.getType(); require(type.isArray() && type.getDimensions() == 1);
        var kind = switch (type.getElementType().getName()) {
            case "int" -> OrderedScalarReduction.Scalar.INT32; //$NON-NLS-1$
            case "long" -> OrderedScalarReduction.Scalar.INT64; //$NON-NLS-1$
            default -> throw unavailable();
        };
        List<?> statements = method.getBody().statements(); int start = statements.indexOf(declaration);
        require(start >= 0 && start + 3 < statements.size() && statements.get(start + 1) instanceof ForStatement
            && statements.get(start + 2) instanceof VariableDeclarationStatement && statements.get(start + 3) instanceof ForStatement);
        var terms = loop((ForStatement) statements.get(start + 1), access.work); require(terms.step() == 1);
        require(!(unwrap(terms.bound()) instanceof ArrayAccess));
        require(terms.bound().resolveTypeBinding() != null && terms.bound().resolveTypeBinding().isPrimitive()
            && terms.bound().resolveTypeBinding().getName().equals("int")); //$NON-NLS-1$
        require(terms.statement().getBody() instanceof Block);
        List<?> termStatements = ((Block) terms.statement().getBody()).statements();
        require(termStatements.size() >= 2 && termStatements.size() <= 9 && termStatements.getLast() instanceof ForStatement);
        var columns = loop((ForStatement) termStatements.getLast(), access.work);
        require(constant(columns.bound(), access.work) == cells && columns.step() <= 8 && cells % columns.step() == 0);
        require(columns.statement().getBody() instanceof Block);
        int lanes = columns.step();
        var rowDeclarations = new LinkedHashMap<String, VariableDeclarationStatement>();
        var rowVariables = new LinkedHashMap<String, VariableDeclarationFragment>();
        var required = new HashMap<String, Integer>();
        for (int i = 0; i + 1 < termStatements.size(); i++) {
            require(termStatements.get(i) instanceof VariableDeclarationStatement);
            var row = (VariableDeclarationStatement) termStatements.get(i);
            require(row.fragments().size() == 1 && row.getType() instanceof ArrayType);
            var item = (VariableDeclarationFragment) row.fragments().getFirst();
            require(item.resolveBinding() != null && item.resolveBinding().getType().getDimensions() == 1
                && item.resolveBinding().getType().getElementType().isPrimitive() && item.getInitializer() != null);
            access.guard(item.getInitializer());
            String key = item.resolveBinding().getKey();
            rowDeclarations.put(key, row); rowVariables.put(key, item); required.put(key, 0);
        }
        Set<SimpleName> allowedAccumulator = new HashSet<>(); allowedAccumulator.add(variable.getName());
        var updates = new ArrayList<Assignment>();
        java.util.function.Consumer<ArrayAccess> read = array -> {
            require(array.getArray() instanceof SimpleName && variable(array.getArray()) != null);
            String key = variable(array.getArray()).getKey(); require(required.containsKey(key));
            int maximum = -1;
            for (int index = 0; index < cells; index += lanes) {
                int value = index(array.getIndex(), columns.variable(), index, access.work, 0);
                require(value >= 0 && value <= 4095); maximum = Math.max(maximum, value);
            }
            required.merge(key, maximum + 1, Math::max);
        };
        for (Object statement : ((Block) columns.statement().getBody()).statements()) {
            access.work.charge(1);
            if (statement instanceof VariableDeclarationStatement local) {
                require(local.getType().isPrimitiveType());
                for (Object fragment : local.fragments()) {
                    var item = (VariableDeclarationFragment) fragment; require(item.getInitializer() != null);
                    access.scalar(item.getInitializer(), read);
                }
            } else if (statement instanceof ExpressionStatement expression && expression.getExpression() instanceof Assignment update) {
                require(update.getOperator() != Assignment.Operator.ASSIGN && update.getLeftHandSide() instanceof ArrayAccess);
                require(update.getOperator() != Assignment.Operator.DIVIDE_ASSIGN && update.getOperator() != Assignment.Operator.REMAINDER_ASSIGN);
                var target = (ArrayAccess) update.getLeftHandSide();
                require(target.getArray() instanceof SimpleName && same(variable(target.getArray()), binding));
                int lane = updates.size(); require(lane < lanes);
                for (int column = 0; column < cells; column += lanes) require(index(target.getIndex(), columns.variable(), column, access.work, 0) == column + lane);
                allowedAccumulator.add((SimpleName) target.getArray());
                access.scalar(update.getRightHandSide(), read); updates.add(update);
            } else throw unavailable();
        }
        require(updates.size() == lanes);
        var output = (VariableDeclarationStatement) statements.get(start + 2);
        require(output.fragments().size() == 1 && output.getType() instanceof ArrayType);
        var outputVariable = (VariableDeclarationFragment) output.fragments().getFirst();
        require(outputVariable.resolveBinding() != null && outputVariable.getInitializer() != null);
        access.guard(outputVariable.getInitializer());
        var finalizer = loop((ForStatement) statements.get(start + 3), access.work);
        require(finalizer.step() == 1 && constant(finalizer.bound(), access.work) == cells && finalizer.statement().getBody() instanceof Block);
        var finalStatements = ((Block) finalizer.statement().getBody()).statements();
        require(finalStatements.size() == 1 && finalStatements.getFirst() instanceof ExpressionStatement);
        var finalExpression = ((ExpressionStatement) finalStatements.getFirst()).getExpression();
        require(finalExpression instanceof Assignment);
        var store = (Assignment) finalExpression;
        require(store.getOperator() == Assignment.Operator.ASSIGN && store.getLeftHandSide() instanceof ArrayAccess);
        var target = (ArrayAccess) store.getLeftHandSide();
        require(same(variable(target.getArray()), outputVariable.resolveBinding()) && same(variable(target.getIndex()), finalizer.variable()));
        access.scalar(store.getRightHandSide(), array -> {
            require(array.getArray() instanceof SimpleName && same(variable(array.getArray()), binding)
                && same(variable(array.getIndex()), finalizer.variable()));
            allowedAccumulator.add((SimpleName) array.getArray());
        });
        int end = finalizer.statement().getStartPosition() + finalizer.statement().getLength();
        if (start + 4 < statements.size() && statements.get(start + 4) instanceof ExpressionStatement expression
                && expression.getExpression() instanceof MethodInvocation clear && access.clear(clear, binding)) {
            allowedAccumulator.add((SimpleName) unwrap((Expression) clear.arguments().getFirst()));
            end = expression.getStartPosition() + expression.getLength();
        }
        method.accept(new ASTVisitor() {
            @Override public void preVisit(ASTNode node) { access.work.charge(1); }
            @Override public boolean visit(SimpleName name) {
                if (same(name.resolveBinding(), binding)) require(allowedAccumulator.contains(name));
                return true;
            }
        });
        var rows = new ArrayList<Row>();
        for (var entry : rowVariables.entrySet()) {
            String key = entry.getKey(); require(required.get(key) > 0);
            rows.add(new Row(rowDeclarations.get(key), entry.getValue(), required.get(key)));
        }
        return new Region(method, declaration, binding, kind, cells, lanes, terms, columns, List.copyOf(rows), output,
            outputVariable, finalizer, store, List.copyOf(updates), declaration.getStartPosition(), end);
    }

    private static Loop loop(ForStatement loop, CertificateWork work) {
        require(loop.initializers().size() == 1 && loop.initializers().getFirst() instanceof VariableDeclarationExpression
            && loop.updaters().size() == 1 && loop.getExpression() instanceof InfixExpression);
        var initializer = (VariableDeclarationExpression) loop.initializers().getFirst();
        require(initializer.fragments().size() == 1 && initializer.getType().isPrimitiveType()
            && ((PrimitiveType) initializer.getType()).getPrimitiveTypeCode() == PrimitiveType.INT);
        var variable = (VariableDeclarationFragment) initializer.fragments().getFirst(); require(constant(variable.getInitializer(), work) == 0);
        var condition = (InfixExpression) loop.getExpression();
        require(condition.getOperator() == InfixExpression.Operator.LESS && condition.extendedOperands().isEmpty()
            && same(variable(condition.getLeftOperand()), variable.resolveBinding()));
        Expression update = (Expression) loop.updaters().getFirst(); int step;
        if (update instanceof PrefixExpression prefix && prefix.getOperator() == PrefixExpression.Operator.INCREMENT
                && same(variable(prefix.getOperand()), variable.resolveBinding())) step = 1;
        else if (update instanceof PostfixExpression postfix && postfix.getOperator() == PostfixExpression.Operator.INCREMENT
                && same(variable(postfix.getOperand()), variable.resolveBinding())) step = 1;
        else if (update instanceof Assignment assignment && assignment.getOperator() == Assignment.Operator.PLUS_ASSIGN
                && same(variable(assignment.getLeftHandSide()), variable.resolveBinding())) step = constant(assignment.getRightHandSide(), work);
        else throw unavailable();
        require(step > 0 && step <= 8);
        return new Loop(loop, variable.resolveBinding(), condition.getRightOperand(), step);
    }

    private static int constant(Expression expression, CertificateWork work) {
        if (expression == null || !safeConstant(expression, work, 0) || !(expression.resolveConstantExpressionValue() instanceof Number)) throw unavailable();
        long value = ((Number) expression.resolveConstantExpressionValue()).longValue();
        require(value >= Integer.MIN_VALUE && value <= Integer.MAX_VALUE); return (int)value;
    }
    private static int index(Expression expression, IVariableBinding variable, int value, CertificateWork work, int depth) {
        work.charge(1); require(depth < 32);
        while (expression instanceof ParenthesizedExpression parenthesized) {
            work.charge(1); require(++depth < 32); expression = parenthesized.getExpression();
        }
        if (same(variable(expression), variable)) return value;
        if (expression.resolveConstantExpressionValue() instanceof Number) return constant(expression, work);
        require(expression instanceof InfixExpression);
        var infix = (InfixExpression) expression; require(infix.extendedOperands().isEmpty());
        int left = index(infix.getLeftOperand(), variable, value, work, depth + 1), right = index(infix.getRightOperand(), variable, value, work, depth + 1);
        if (infix.getOperator() == InfixExpression.Operator.PLUS) {
            long sum = (long)left + right; require(sum >= Integer.MIN_VALUE && sum <= Integer.MAX_VALUE); return (int)sum;
        }
        if (infix.getOperator() == InfixExpression.Operator.RIGHT_SHIFT_SIGNED) { require(right >= 0 && right <= 31); return left >> right; }
        if (infix.getOperator() == InfixExpression.Operator.RIGHT_SHIFT_UNSIGNED) { require(right >= 0 && right <= 31); return left >>> right; }
        throw unavailable();
    }

    private static String emit(Region region, String source, JavaAccumulatorAccess access) {
        String prefix = "scalar"; //$NON-NLS-1$
        while (true) { access.work.charge(source.length()); if (!source.contains(prefix)) break; prefix += "_"; } //$NON-NLS-1$
        String safe = prefix + "Safe", output = prefix + "Output", count = prefix + "Count"; //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
        String i = region.terms().variable().getName(), j = region.columns().variable().getName();
        String outputType = region.output().getType().toString();
        Expression outputSource = region.outputVariable().getInitializer();
        var text = new StringBuilder("{\n// Inputs and reference bindings stay stable; output is exclusive; sufficient heap.\n"); //$NON-NLS-1$
        text.append("boolean ").append(safe).append(" = false;\n").append(outputType).append(' ').append(output).append(" = null;\nint ").append(count).append(" = 0;\ntry {\n"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
        text.append(safe).append(" = (").append(access.guard(outputSource)).append(") && (") //$NON-NLS-1$ //$NON-NLS-2$
            .append(access.guard(region.terms().bound())).append(");\n"); //$NON-NLS-1$
        text.append(output).append(" = ").append(safe).append(" ? ").append(outputSource).append(" : null;\n"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
        text.append(count).append(" = ").append(safe).append(" ? ").append(region.terms().bound()).append(" : 0;\n"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
        text.append(safe).append(" = ").append(safe).append(" && ").append(output).append(" != null && ").append(output).append(".length >= ") //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
            .append(region.cells()).append(" && ").append(count).append(" >= 0 && ").append(count).append(" <= 4096;\n"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
        text.append("for (int ").append(i).append(" = 0; ").append(safe).append(" && ").append(i).append(" < ").append(count).append("; ++").append(i).append(") {\n"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$ //$NON-NLS-5$ //$NON-NLS-6$
        for (var row : region.rows()) {
            String name = row.variable().getName().getIdentifier();
            text.append("if (").append(safe).append(") {\n").append(safe).append(" = ").append(access.guard(row.variable().getInitializer())).append(";\n") //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
                .append("if (").append(safe).append(") {\n").append(piece(source, row.declaration())).append('\n') //$NON-NLS-1$ //$NON-NLS-2$
                .append(safe).append(" = ").append(name).append(" != null && ").append(name).append(".length >= ").append(row.required()); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
            if (row.variable().resolveBinding().getType().isEqualTo(region.outputVariable().resolveBinding().getType()))
                text.append(" && ").append(name).append(" != ").append(output); //$NON-NLS-1$ //$NON-NLS-2$
            text.append(";\n}\n}\n"); //$NON-NLS-1$
        }
        text.append("}\n} catch (java.lang.NullPointerException ").append(prefix).append("Unavailable) {\n").append(safe).append(" = false;\n}\n"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
        text.append("if (").append(safe).append(") {\n").append(outputType).append(' ').append(region.outputVariable().getName()).append(" = ").append(output).append(";\n") //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
            .append("for (int ").append(j).append(" = 0; ").append(j).append(" < ").append(region.cells()).append("; ").append(j).append(" += ").append(region.lanes()).append(") {\n"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$ //$NON-NLS-5$ //$NON-NLS-6$
        String scalarType = region.kind() == OrderedScalarReduction.Scalar.INT32 ? "int" : "long"; //$NON-NLS-1$ //$NON-NLS-2$
        for (int lane = 0; lane < region.lanes(); lane++) text.append(scalarType).append(' ').append(prefix).append(lane).append(" = 0;\n"); //$NON-NLS-1$
        text.append("for (int ").append(i).append(" = 0; ").append(i).append(" < ").append(count).append("; ++").append(i).append(") {\n"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$ //$NON-NLS-5$
        for (var row : region.rows()) text.append(piece(source, row.declaration())).append('\n');
        String body = piece(source, region.columns().statement().getBody());
        var replacements = new ArrayList<Replacement>();
        for (int lane = 0; lane < region.lanes(); lane++) {
            var lhs = region.updates().get(lane).getLeftHandSide();
            replacements.add(new Replacement(lhs.getStartPosition() - region.columns().statement().getBody().getStartPosition(), lhs.getLength(), prefix + lane));
        }
        text.append(replace(body, replacements)).append("\n}\n"); //$NON-NLS-1$
        for (int lane = 0; lane < region.lanes(); lane++) {
            String finalizer = piece(source, region.store());
            var edits = new ArrayList<Replacement>(); final int currentLane = lane; String scalar = prefix + lane;
            region.store().accept(new ASTVisitor() {
                @Override public boolean visit(ArrayAccess array) {
                    if (same(variable(array.getArray()), region.accumulator())) {
                        edits.add(new Replacement(array.getStartPosition() - region.store().getStartPosition(), array.getLength(), scalar)); return false;
                    }
                    return true;
                }
                @Override public boolean visit(SimpleName name) {
                    if (same(name.resolveBinding(), region.finalizer().variable())) edits.add(new Replacement(name.getStartPosition() - region.store().getStartPosition(), name.getLength(), "(" + j + " + " + currentLane + ")")); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
                    return true;
                }
            });
            text.append(replace(finalizer, edits)).append(";\n"); //$NON-NLS-1$
        }
        text.append("}\n} else {\n").append(source, region.start(), region.end()).append("\n}\n}"); //$NON-NLS-1$ //$NON-NLS-2$
        access.work.charge(text.length()); return text.toString();
    }

    private record Replacement(int start, int length, String text) { }
    private static String replace(String original, List<Replacement> edits) {
        var text = new StringBuilder(original);
        edits.stream().sorted(Comparator.comparingInt(Replacement::start).reversed()).forEach(edit -> text.replace(edit.start(), edit.start() + edit.length(), edit.text()));
        return text.toString();
    }
    private static String piece(String source, ASTNode node) { return source.substring(node.getStartPosition(), node.getStartPosition() + node.getLength()); }

    private static List<JavaStructuralRewritePlan.Invocation> calls(MethodDeclaration before, CompilationUnit changed, CertificateWork work) {
        var caller = symbol(before.resolveBinding()); var old = invocations(before, work);
        var result = new ArrayList<JavaStructuralRewritePlan.Invocation>();
        changed.accept(new ASTVisitor() {
            @Override public boolean visit(MethodDeclaration method) {
                if (symbol(method.resolveBinding()).equals(caller)) {
                    var after = invocations(method, work); var targets = new HashSet<>(old.keySet()); targets.addAll(after.keySet());
                    for (var target : targets) result.add(new JavaStructuralRewritePlan.Invocation(caller, target, old.getOrDefault(target, 0), after.getOrDefault(target, 0)));
                }
                return false;
            }
        });
        return result;
    }
    private static Map<JavaStructuralRewritePlan.Method, Integer> invocations(MethodDeclaration method, CertificateWork work) {
        var result = new HashMap<JavaStructuralRewritePlan.Method, Integer>();
        method.getBody().accept(new ASTVisitor() {
            @Override public void preVisit(ASTNode node) { work.charge(1); }
            @Override public boolean visit(MethodInvocation call) { result.merge(symbol(call.resolveMethodBinding()), 1, Integer::sum); return true; }
        });
        return result;
    }
    private static JavaStructuralRewritePlan.Method symbol(IMethodBinding binding) {
        if (binding == null || binding.isRecovered()) throw unavailable(); binding = binding.getMethodDeclaration();
        return new JavaStructuralRewritePlan.Method(type(binding.getDeclaringClass()), binding.isConstructor() ? "<init>" : binding.getName(), //$NON-NLS-1$
            java.util.Arrays.stream(binding.getParameterTypes()).map(JavaScalarAccumulator::type).toList(),
            binding.isConstructor() ? "void" : type(binding.getReturnType())); //$NON-NLS-1$
    }

    private static String type(ITypeBinding binding) {
        if (binding.isArray()) return type(binding.getElementType()) + "[]".repeat(binding.getDimensions()); //$NON-NLS-1$
        if (binding.isPrimitive()) return binding.getName();
        var erased = binding.getErasure(); String binary = erased.getBinaryName();
        return binary == null ? erased.getQualifiedName() : binary;
    }

    private static Map<String, CompilationUnit> parse(Map<String, String> sources, List<String> classpath, int targetJava,
            IProgressMonitor monitor, CertificateWork work) {
        Path temporary = null;
        try {
            temporary = Files.createTempDirectory("ordered-accumulator-"); //$NON-NLS-1$
            var names = new HashMap<String, String>();
            for (var entry : sources.entrySet()) {
                work.charge(entry.getValue().length());
                Path path = temporary.resolve(entry.getKey()).normalize(), directory = path.getParent();
                if (!path.startsWith(temporary) || path.equals(temporary) || directory == null) throw unavailable();
                Files.createDirectories(directory); Files.writeString(path, entry.getValue()); names.put(path.toString(), entry.getKey());
            }
            var parser = ASTParser.newParser(AST.getJLSLatest());
            var options = new HashMap<String, String>();
            JavaCore.setComplianceOptions(targetJava == 8 ? "1.8" : Integer.toString(targetJava), options); //$NON-NLS-1$
            options.put(JavaCore.COMPILER_DOC_COMMENT_SUPPORT, JavaCore.ENABLED); parser.setCompilerOptions(options);
            parser.setEnvironment(classpath.toArray(String[]::new), new String[] {temporary.toString()}, new String[] {"UTF-8"}, true); //$NON-NLS-1$
            parser.setResolveBindings(true);
            var result = new HashMap<String, CompilationUnit>();
            parser.createASTs(names.keySet().toArray(String[]::new), null, new String[0], new FileASTRequestor() {
                @Override public void acceptAST(String path, CompilationUnit ast) {
                    work.charge(1);
                    ast.accept(new ASTVisitor() { @Override public void preVisit(ASTNode node) { work.charge(1); } });
                    for (var problem : ast.getProblems()) require(!problem.isError());
                    result.put(names.get(path), ast);
                }
            }, monitor);
            require(result.size() == sources.size()); return result;
        } catch (IOException failure) { throw new UncheckedIOException(failure);
        } finally {
            if (temporary != null) try (var files = Files.walk(temporary)) {
                for (var file : files.sorted(Comparator.reverseOrder()).toList()) Files.delete(file);
            } catch (IOException failure) { throw new UncheckedIOException(failure); }
        }
    }
}
