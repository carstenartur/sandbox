/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.internal.corext.fix.math;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.jdt.core.dom.*;
import org.eclipse.jface.text.BadLocationException;
import org.eclipse.jface.text.Document;
import de.regelsuche.math.algorithms.planning.OrderedScalarReduction;
import de.regelsuche.sdk.optimization.OrderedScalarReductionSdk;
import static org.sandbox.jdt.internal.corext.fix.math.JavaPrivateArraySource.*;

/** A source-proved singleton block of independent integer folds, with unchanged term order. */
final class JavaPrivateArrayScalars {
    private record Source(Local local, ForStatement loop, ReturnStatement result, List<ArrayAccess> occurrences) {
        List<Statement> statements() { return List.of(local.declaration(), loop, result); }
        int start() { return local.declaration().getStartPosition(); }
        int length() { return result.getStartPosition() + result.getLength() - start(); }
    }
    private record Terms(IVariableBinding index, IVariableBinding input) { }
    private JavaPrivateArrayScalars() { }

    static void optimize(CompilationUnit ast, String source, MathCleanUpOptions options, IProgressMonitor monitor,
            int selection, int selectionLength, Map<String, String> compiler, MathematicalAnalysis.SourceEnvironment environment,
            List<MathematicalAnalysis.Replacement> replacements, List<MathematicalAnalysis.VerifiedRegion> evidence,
            List<MathematicalAnalysis.Diagnostic> diagnostics, JavaValueSourceSummary.Work work) {
        if (!options.privateArrayStorage()) return;
        try {
            var names = names(ast, work);
            var blocks = new ArrayList<Block>();
            ast.accept(new ASTVisitor() {
                @Override public boolean preVisit2(ASTNode node) { work.charge(1); return true; }
                @Override public boolean visit(Block block) {
                    if (block.statements().size() >= 3 && blocks.size() < options.maxStates()) blocks.add(block);
                    return true;
                }
            });
            for (var block : blocks) {
                try {
                    var original = admit(ast, block, options, work);
                    if (original == null) continue;
                    work.charge(replacements.size());
                    if (selection >= 0 && !overlaps(original.start(), original.length(), selection, Math.max(1, selectionLength))
                            || replacements.stream().anyMatch(edit -> overlaps(original.start(), original.length(), edit.offset(), edit.length()))) continue;
                    var checked = OrderedScalarReductionSdk.search(model(original.local()), work.allocate(128, options), work);
                    if (checked.verified().isEmpty()) continue;
                    var storage = new ArrayList<String>();
                    for (int i = 0; i < original.local().cells(); i++) storage.add(fresh(names, "accumulator" + i)); //$NON-NLS-1$
                    var receipt = new JavaPrivateArrayEvidence(JavaPrivateArrayEvidence.Kind.SCALAR_LOCALS,
                            MathematicalAnalysis.digest(source), original.local().binding().getKey(), original.local().elementType(),
                            original.local().cells(), List.of(), storage);
                    String replacement = emit(source, original, receipt);
                    work.charge(4L * source.length() + 4L * replacement.length());
                    var plan = JavaSourceRewritePlan.replaceStatementRange(ast, source, original.statements(), replacement);
                    var document = new Document(source); plan.newEdit(source).apply(document);
                    var after = MathematicalAnalysis.checkGeneratedSource(ast, source, document.get(), compiler,
                            options.targetJava(), monitor, environment, GeneratedSourceDiagnostics.edits(plan));
                    verify(original, after, original.start(), replacement.length(), receipt, options, work);
                    replacements.add(new MathematicalAnalysis.Replacement(original.start(), original.length(), replacement,
                            "Use source-proved scalar accumulators with the original integer update order")); //$NON-NLS-1$
                    evidence.add(new MathematicalAnalysis.VerifiedRegion(original.start(), original.length(), null, null,
                            source.substring(original.start(), original.start() + original.length()), replacement, null, plan,
                            null, null, null, null, null, null, null, null, null, null, null, receipt));
                    diagnostics.add(new MathematicalAnalysis.Diagnostic("VERIFIED_PRIVATE_SCALARS", //$NON-NLS-1$
                            MathCleanUpOptions.PRIVATE_ARRAY_CONTRACT, original.start(), original.length(), MathematicalAnalysis.Stage.PROOF));
                } catch (JavaValueSourceSummary.DeadlineExceeded expired) { throw expired; }
                catch (JavaValueSourceSummary.WorkLimitExceeded exhausted) { throw exhausted; }
                catch (IllegalArgumentException | BadLocationException unsupported) {
                    // Unproved input ownership or an effectful/partial fold is not a conditional automatic rewrite.
                }
            }
        } catch (JavaValueSourceSummary.DeadlineExceeded expired) { throw expired; }
        catch (JavaValueSourceSummary.WorkLimitExceeded exhausted) {
            diagnostics.add(new MathematicalAnalysis.Diagnostic("BUDGET_EXCEEDED", //$NON-NLS-1$
                    "Private scalar source and replay share the file budget", 0, source.length(), MathematicalAnalysis.Stage.BUDGET)); //$NON-NLS-1$
        }
    }

    private static Source admit(CompilationUnit ast, Block scope, MathCleanUpOptions options, JavaValueSourceSummary.Work work) {
        var statements = scope.statements();
        if (statements.size() < 3) return null;
        int first = statements.size() - 3;
        var accumulator = local(statements.get(first), options);
        if (accumulator == null || accumulator.cells() > 8 || !noComments(ast, accumulator.declaration(), work)
                || !(statements.get(first + 1) instanceof ForStatement loop) || !(loop.getBody() instanceof Block body)
                || !(statements.get(first + 2) instanceof ReturnStatement result)) return null;
        var terms = terms(ast, scope, accumulator, loop, work);
        if (terms == null) return null;
        var occurrences = new ArrayList<ArrayAccess>();
        int lane = 0;
        for (Object value : body.statements()) {
            work.charge(1);
            if (value instanceof VariableDeclarationStatement declaration && lane == 0) {
                for (Object item : declaration.fragments()) {
                    var variable = (VariableDeclarationFragment) item;
                    if (variable.resolveBinding() == null || !variable.resolveBinding().getType().isPrimitive()) throw rejected();
                    pure(variable.getInitializer(), -2, accumulator, terms, occurrences, work);
                }
            } else if (value instanceof ExpressionStatement statement && statement.getExpression() instanceof Assignment update
                    && update.getOperator() != Assignment.Operator.DIVIDE_ASSIGN && update.getOperator() != Assignment.Operator.REMAINDER_ASSIGN
                    && update.getLeftHandSide() instanceof ArrayAccess access && cell(access, accumulator) == lane) {
                occurrences.add(access);
                pure(update.getRightHandSide(), lane, accumulator, terms, occurrences, work);
                lane++;
            } else throw rejected();
        }
        if (lane != accumulator.cells()) return null;
        pure(result.getExpression(), -1, accumulator, new Terms(null, null), occurrences, work);
        // Every identity use must be one of the checked coordinate reads/writes; no alias is inferred from final.
        scope.accept(new ASTVisitor() {
            @Override public boolean preVisit2(ASTNode node) { work.charge(1); return true; }
            @Override public boolean visit(SimpleName name) {
                if (accumulator.binding().isEqualTo(name.resolveBinding()) && name != accumulator.variable().getName()
                        && (!(name.getParent() instanceof ArrayAccess access) || access.getArray() != name || !occurrences.contains(access))) throw rejected();
                return true;
            }
        });
        for (var access : occurrences) if (!noComments(ast, access, work)) return null;
        return new Source(accumulator, loop, result, List.copyOf(occurrences));
    }

    private static Terms terms(CompilationUnit ast, Block scope, Local accumulator, ForStatement loop, JavaValueSourceSummary.Work work) {
        if (loop.initializers().size() != 1 || !(loop.initializers().getFirst() instanceof VariableDeclarationExpression initial)
                || initial.fragments().size() != 1 || !(initial.fragments().getFirst() instanceof VariableDeclarationFragment variable)
                || !Integer.valueOf(0).equals(variable.getInitializer() == null ? null : variable.getInitializer().resolveConstantExpressionValue())
                || variable.resolveBinding() == null || !"int".equals(variable.resolveBinding().getType().getName()) //$NON-NLS-1$
                || !(loop.getExpression() instanceof InfixExpression bound) || bound.hasExtendedOperands()
                || bound.getOperator() != InfixExpression.Operator.LESS || !same(bound.getLeftOperand(), variable.resolveBinding())
                || loop.updaters().size() != 1 || !(loop.updaters().getFirst() instanceof PostfixExpression update)
                || update.getOperator() != PostfixExpression.Operator.INCREMENT || !same(update.getOperand(), variable.resolveBinding())) return null;
        Expression upper = bound.getRightOperand();
        if (upper.resolveConstantExpressionValue() instanceof Integer) return new Terms(variable.resolveBinding(), null);
        if (upper instanceof SimpleName name && primitiveLocal(name) && name.resolveBinding() instanceof IVariableBinding binding
                && binding.isEffectivelyFinal() && "int".equals(binding.getType().getName())) return new Terms(variable.resolveBinding(), null); //$NON-NLS-1$
        if (!(upper instanceof QualifiedName length) || !"length".equals(length.getName().getIdentifier()) //$NON-NLS-1$
                || !(length.getQualifier() instanceof SimpleName input) || !(input.resolveBinding() instanceof IVariableBinding binding)
                || binding.isField() || binding.isRecovered() || !binding.isEffectivelyFinal() && !Modifier.isFinal(binding.getModifiers())
                || !binding.getType().isArray() || binding.getType().getDimensions() != 1 || !binding.getType().getElementType().isPrimitive()
                || !List.of("int", "long").contains(binding.getType().getElementType().getName()) //$NON-NLS-1$ //$NON-NLS-2$
                || !(ast.findDeclaringNode(binding) instanceof VariableDeclarationFragment declared)
                || !(declared.getParent() instanceof VariableDeclarationStatement declaration) || declaration.getParent() != scope
                || declaration.getStartPosition() >= accumulator.declaration().getStartPosition()) return null;
        Expression initializer = declared.getInitializer();
        boolean fresh = initializer instanceof ArrayCreation;
        if (initializer instanceof MethodInvocation clone && "clone".equals(clone.getName().getIdentifier()) //$NON-NLS-1$
                && clone.arguments().isEmpty() && clone.resolveMethodBinding() != null && clone.getExpression() != null
                && clone.getExpression().resolveTypeBinding() != null && clone.getExpression().resolveTypeBinding().isArray()) fresh = true;
        if (!fresh) return null;
        scope.accept(new ASTVisitor() {
            @Override public boolean preVisit2(ASTNode node) { work.charge(1); return true; }
            @Override public boolean visit(SimpleName name) {
                if (binding.isEqualTo(name.resolveBinding()) && name != declared.getName() && name != input
                        && (!(name.getParent() instanceof ArrayAccess access) || access.getArray() != name
                            || access.getStartPosition() < loop.getBody().getStartPosition()
                            || access.getStartPosition() + access.getLength() > loop.getBody().getStartPosition() + loop.getBody().getLength())) throw rejected();
                return true;
            }
        });
        return new Terms(variable.resolveBinding(), binding);
    }

    /** Total, effect-free integer expressions; input cells belong to a nonescaping snapshot and use the bounded term index. */
    private static void pure(Expression expression, int lane, Local accumulator, Terms terms,
            List<ArrayAccess> occurrences, JavaValueSourceSummary.Work work) {
        work.charge(1);
        if (expression == null) throw rejected();
        if (expression instanceof ArrayAccess access) {
            if (same(access.getArray(), accumulator.binding())) {
                int index = cell(access, accumulator);
                if (lane == -2 || lane >= 0 && index != lane) throw rejected();
                occurrences.add(access);
            } else if (!same(access.getArray(), terms.input()) || !same(access.getIndex(), terms.index())) throw rejected();
            return;
        }
        if (expression instanceof ArrayCreation creation && lane == -1 && creation.dimensions().isEmpty()
                && creation.getInitializer() != null && creation.resolveTypeBinding().getDimensions() == 1
                && creation.resolveTypeBinding().getElementType().isPrimitive()) {
            for (Object value : creation.getInitializer().expressions()) pure((Expression) value, lane, accumulator, terms, occurrences, work);
            return;
        }
        var type = expression.resolveTypeBinding();
        if (type == null || !type.isPrimitive() || "float".equals(type.getName()) || "double".equals(type.getName())) throw rejected(); //$NON-NLS-1$ //$NON-NLS-2$
        if (expression.resolveConstantExpressionValue() != null) return;
        if (expression instanceof SimpleName name && primitiveLocal(name)) return;
        if (expression instanceof ParenthesizedExpression parenthesized) {
            pure(parenthesized.getExpression(), lane, accumulator, terms, occurrences, work); return;
        }
        if (expression instanceof CastExpression cast && cast.getType().isPrimitiveType()) {
            pure(cast.getExpression(), lane, accumulator, terms, occurrences, work); return;
        }
        if (expression instanceof PrefixExpression prefix && prefix.getOperator() != PrefixExpression.Operator.INCREMENT
                && prefix.getOperator() != PrefixExpression.Operator.DECREMENT) {
            pure(prefix.getOperand(), lane, accumulator, terms, occurrences, work); return;
        }
        if (expression instanceof InfixExpression infix) {
            if (infix.getOperator() == InfixExpression.Operator.DIVIDE || infix.getOperator() == InfixExpression.Operator.REMAINDER) throw rejected();
            pure(infix.getLeftOperand(), lane, accumulator, terms, occurrences, work);
            pure(infix.getRightOperand(), lane, accumulator, terms, occurrences, work);
            for (Object value : infix.extendedOperands()) pure((Expression) value, lane, accumulator, terms, occurrences, work);
            return;
        }
        if (expression instanceof ConditionalExpression conditional) {
            pure(conditional.getExpression(), lane, accumulator, terms, occurrences, work);
            pure(conditional.getThenExpression(), lane, accumulator, terms, occurrences, work);
            pure(conditional.getElseExpression(), lane, accumulator, terms, occurrences, work); return;
        }
        throw rejected();
    }

    private static OrderedScalarReduction.Reduction model(Local local) {
        return new OrderedScalarReduction.Reduction("int".equals(local.elementType()) ? OrderedScalarReduction.Scalar.INT32 //$NON-NLS-1$
                : OrderedScalarReduction.Scalar.INT64, local.cells(), List.of(OrderedScalarReduction.Axis.TERM, OrderedScalarReduction.Axis.BLOCK),
                OrderedScalarReduction.Storage.PRIVATE_ARRAY);
    }

    private static String emit(String source, Source original, JavaPrivateArrayEvidence receipt) {
        String newline = source.contains("\r\n") ? "\r\n" : "\n"; //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
        var text = new StringBuilder(source.substring(original.start(), original.start() + original.length()));
        var occurrences = new ArrayList<>(original.occurrences());
        occurrences.sort(Comparator.comparingInt(ASTNode::getStartPosition).reversed());
        for (var access : occurrences) {
            int offset = access.getStartPosition() - original.start();
            text.replace(offset, offset + access.getLength(), receipt.storageNames().get(cell(access, original.local())));
        }
        var locals = new StringBuilder();
        for (String name : receipt.storageNames()) locals.append(receipt.elementType()).append(' ').append(name).append(" = 0;").append(newline); //$NON-NLS-1$
        text.replace(0, original.local().declaration().getLength(), locals.toString());
        return "{" + newline + text + newline + "}"; //$NON-NLS-1$ //$NON-NLS-2$
    }

    static void verifyCombined(CompilationUnit before, CompilationUnit after, String source, String generated,
            MathematicalAnalysis.VerifiedRegion region, List<MathematicalAnalysis.Replacement> edits,
            MathCleanUpOptions options, JavaValueSourceSummary.Work work) {
        var receipt = region.privateArray();
        if (!options.privateArrayStorage() || receipt == null || receipt.kind() != JavaPrivateArrayEvidence.Kind.SCALAR_LOCALS
                || !receipt.sourceSha256().equals(MathematicalAnalysis.digest(source))) throw rejected();
        var anchor = region.sourcePlan().nodes().getFirst();
        ASTNode first = NodeFinder.perform(before, anchor.offset(), anchor.length());
        if (!(first instanceof VariableDeclarationStatement) || !(first.getParent() instanceof Block block)) throw rejected();
        var original = admit(before, block, options, work);
        if (original == null || original.start() != region.offset() || original.length() != region.length()) throw rejected();
        int shift = 0;
        for (var edit : edits) {
            work.charge(1);
            if (edit.offset() < region.offset()) shift += edit.replacement().length() - edit.length();
        }
        int start = region.offset() + shift;
        if (!generated.regionMatches(start, region.replacement(), 0, region.replacement().length())) throw rejected();
        verify(original, after, start, region.replacement().length(), receipt, options, work);
    }

    /** Checks each original indexed occurrence against the actual binding of its emitted scalar. */
    private static void verify(Source source, CompilationUnit after, int start, int length,
            JavaPrivateArrayEvidence receipt, MathCleanUpOptions options, JavaValueSourceSummary.Work work) {
        if (!source.local().binding().getKey().equals(receipt.arrayBinding()) || source.local().cells() != receipt.cells()
                || !source.local().elementType().equals(receipt.elementType()) || !receipt.resetCells().isEmpty()
                || receipt.storageNames().size() != receipt.cells()) throw rejected();
        var originalNames = names((CompilationUnit) source.loop().getRoot(), work);
        for (String name : receipt.storageNames()) if (!originalNames.add(name)) throw rejected();
        var original = model(source.local());
        var target = new OrderedScalarReduction.Reduction(original.scalar(), original.lanes(),
                List.of(OrderedScalarReduction.Axis.BLOCK, OrderedScalarReduction.Axis.TERM), OrderedScalarReduction.Storage.BLOCK_LOCALS);
        var plan = new OrderedScalarReduction.Plan(original, target, java.util.EnumSet.allOf(OrderedScalarReduction.Guard.class));
        var checked = OrderedScalarReductionSdk.verify(original, plan, work.allocate(128, options), work);
        if (checked.verified().isEmpty() || !(NodeFinder.perform(after, start, length) instanceof Block envelope)
                || envelope.getStartPosition() != start || envelope.getLength() != length || envelope.statements().size() != receipt.cells() + 2) throw rejected();
        work.charge(source.length() + (long) envelope.getLength());
        var scalars = new ArrayList<IVariableBinding>();
        for (int i = 0; i < receipt.cells(); i++) {
            if (!(envelope.statements().get(i) instanceof VariableDeclarationStatement declaration) || declaration.fragments().size() != 1
                    || !(declaration.fragments().getFirst() instanceof VariableDeclarationFragment variable)
                    || variable.resolveBinding() == null || !variable.resolveBinding().getType().isPrimitive()
                    || !receipt.elementType().equals(variable.resolveBinding().getType().getName())
                    || !receipt.storageNames().get(i).equals(variable.getName().getIdentifier())
                    || !(variable.getInitializer() instanceof NumberLiteral zero) || !Integer.valueOf(0).equals(zero.resolveConstantExpressionValue())) throw rejected();
            scalars.add(variable.resolveBinding());
        }
        var matcher = new ASTMatcher() {
            @Override public boolean match(ArrayAccess access, Object candidate) {
                work.charge(1);
                return same(access.getArray(), source.local().binding())
                        ? candidate instanceof SimpleName name && scalars.get(cell(access, source.local())).isEqualTo(name.resolveBinding())
                        : super.match(access, candidate);
            }
        };
        if (!source.loop().subtreeMatch(matcher, envelope.statements().get(receipt.cells()))
                || !source.result().subtreeMatch(matcher, envelope.statements().get(receipt.cells() + 1))) throw rejected();
    }
}
