/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.internal.corext.fix.math;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.jdt.core.dom.*;
import org.eclipse.jface.text.BadLocationException;
import org.eclipse.jface.text.Document;
import de.regelsuche.math.algorithms.planning.ScratchReuse;
import de.regelsuche.sdk.optimization.ScratchReuseSdk;
import static org.sandbox.jdt.internal.corext.fix.math.JavaPrivateArraySource.*;

/** Proves loop-local ownership and realizes the shared kernel's reset plan in ordinary Java. */
final class JavaPrivateArrayReuse {
    private record Count(Expression bound, boolean guarded) { }
    private record Source(ForStatement loop, Block body, Local local, ScratchReuse.Borrower borrower, Count count) { }
    private JavaPrivateArrayReuse() { }

    static void optimize(CompilationUnit ast, String source, MathCleanUpOptions options, IProgressMonitor monitor,
            int selection, int selectionLength, Map<String, String> compiler, MathematicalAnalysis.SourceEnvironment environment,
            List<MathematicalAnalysis.Replacement> replacements, List<MathematicalAnalysis.VerifiedRegion> evidence,
            List<MathematicalAnalysis.Diagnostic> diagnostics, JavaValueSourceSummary.Work work) {
        if (!options.privateArrayStorage()) return;
        try {
            var names = names(ast, work);
            var loops = new ArrayList<ForStatement>();
            ast.accept(new ASTVisitor() {
                @Override public boolean preVisit2(ASTNode node) { work.charge(1); return true; }
                @Override public boolean visit(ForStatement loop) {
                    if (loops.size() < options.maxStates()) loops.add(loop);
                    return true;
                }
            });
            for (var loop : loops) {
                int start = loop.getStartPosition(), length = loop.getLength();
                work.charge(1L + replacements.size());
                if (selection >= 0 && !overlaps(start, length, selection, Math.max(1, selectionLength))
                        || replacements.stream().anyMatch(edit -> overlaps(start, length, edit.offset(), edit.length()))) continue;
                try {
                    var original = admit(ast, loop, options, work);
                    if (original == null) continue;
                    long allowance = allowance(original, work);
                    var selected = ScratchReuseSdk.search(original.local().cells(), List.of(original.borrower()),
                            work.allocate(allowance, options), work);
                    if (selected.verified().isEmpty()) continue;
                    var plan = selected.verified().orElseThrow().plan();
                    var receipt = new JavaPrivateArrayEvidence(JavaPrivateArrayEvidence.Kind.SCRATCH_REUSE,
                            MathematicalAnalysis.digest(source), original.local().binding().getKey(), original.local().elementType(),
                            plan.cells(), plan.resetCells(), List.of(fresh(names, "scratchBuffer"))); //$NON-NLS-1$
                    String replacement = emit(source, original, receipt);
                    work.charge(4L * source.length() + 4L * replacement.length());
                    var sourcePlan = JavaSourceRewritePlan.replaceStatementRange(ast, source, List.of(loop), replacement);
                    var document = new Document(source);
                    sourcePlan.newEdit(source).apply(document);
                    var after = MathematicalAnalysis.checkGeneratedSource(ast, source, document.get(), compiler,
                            options.targetJava(), monitor, environment, GeneratedSourceDiagnostics.edits(sourcePlan));
                    verify(original, after, start, replacement.length(), receipt, options, work);
                    replacements.add(new MathematicalAnalysis.Replacement(start, length, replacement,
                            "Reuse a proven private scratch array with " + plan.resetCells().size() + " required resets")); //$NON-NLS-1$ //$NON-NLS-2$
                    evidence.add(new MathematicalAnalysis.VerifiedRegion(start, length, null, null,
                            text(source, loop), replacement, null, sourcePlan, null, null, null, null, null, null,
                            null, null, null, null, null, receipt));
                    diagnostics.add(new MathematicalAnalysis.Diagnostic("VERIFIED_PRIVATE_SCRATCH", //$NON-NLS-1$
                            MathCleanUpOptions.PRIVATE_ARRAY_CONTRACT, start, length, MathematicalAnalysis.Stage.PROOF));
                } catch (JavaValueSourceSummary.DeadlineExceeded expired) { throw expired; }
                catch (JavaValueSourceSummary.WorkLimitExceeded exhausted) { throw exhausted; }
                catch (IllegalArgumentException | BadLocationException unsupported) {
                    // A source, ownership, replay or diagnostic failure leaves this region unchanged.
                }
            }
        } catch (JavaValueSourceSummary.DeadlineExceeded expired) { throw expired; }
        catch (JavaValueSourceSummary.WorkLimitExceeded exhausted) {
            diagnostics.add(new MathematicalAnalysis.Diagnostic("BUDGET_EXCEEDED", //$NON-NLS-1$
                    "Private scratch source and replay share the file budget", 0, source.length(), MathematicalAnalysis.Stage.BUDGET)); //$NON-NLS-1$
        }
    }

    private static Source admit(CompilationUnit ast, ForStatement loop, MathCleanUpOptions options, JavaValueSourceSummary.Work work) {
        if (!(loop.getParent() instanceof Block) || !(loop.getBody() instanceof Block body) || body.statements().size() < 2) return null;
        var count = count(loop, work);
        if (count == null) return null;
        var local = local(body.statements().getFirst(), options);
        if (local == null || !noComments(ast, local.creation(), work)) return null;
        // The complete binding-use scan rejects aliases, reference identity, length observations and captures.
        loop.accept(new ASTVisitor() {
            @Override public boolean preVisit2(ASTNode node) { work.charge(1); return true; }
            @Override public boolean visit(SimpleName name) {
                if (local.binding().isEqualTo(name.resolveBinding()) && name != local.variable().getName()) {
                    if (!(name.getParent() instanceof ArrayAccess access) || access.getArray() != name) throw rejected();
                    cell(access, local);
                }
                return true;
            }
        });
        var trace = new ArrayList<ScratchReuse.Access>();
        for (Object item : body.statements().subList(1, body.statements().size())) {
            work.charge(1);
            if (item instanceof VariableDeclarationStatement declaration) {
                for (Object fragment : declaration.fragments()) {
                    var variable = (VariableDeclarationFragment) fragment;
                    if (variable.resolveBinding() == null || !variable.resolveBinding().getType().isPrimitive()) throw rejected();
                    reads(variable.getInitializer(), local, trace, work);
                }
            } else if (item instanceof ExpressionStatement statement) {
                var expression = statement.getExpression();
                if (expression instanceof Assignment assignment) {
                    if (assignment.getLeftHandSide() instanceof ArrayAccess access && same(access.getArray(), local.binding())) {
                        int index = cell(access, local);
                        if (assignment.getOperator() != Assignment.Operator.ASSIGN) trace.add(ScratchReuse.Access.read(index));
                        reads(assignment.getRightHandSide(), local, trace, work);
                        trace.add(ScratchReuse.Access.write(index));
                    } else {
                        reads(assignment.getLeftHandSide(), local, trace, work);
                        reads(assignment.getRightHandSide(), local, trace, work);
                    }
                } else if (expression instanceof PostfixExpression postfix && postfix.getOperand() instanceof ArrayAccess access
                        && same(access.getArray(), local.binding())) {
                    int index = cell(access, local);
                    trace.add(ScratchReuse.Access.read(index)); trace.add(ScratchReuse.Access.write(index));
                } else if (expression instanceof PrefixExpression prefix && (prefix.getOperator() == PrefixExpression.Operator.INCREMENT
                        || prefix.getOperator() == PrefixExpression.Operator.DECREMENT) && prefix.getOperand() instanceof ArrayAccess access
                        && same(access.getArray(), local.binding())) {
                    int index = cell(access, local);
                    trace.add(ScratchReuse.Access.read(index)); trace.add(ScratchReuse.Access.write(index));
                } else reads(expression, local, trace, work);
            } else throw rejected();
        }
        if (trace.stream().noneMatch(ScratchReuse.Access::write)) return null;
        return new Source(loop, body, local, new ScratchReuse.Borrower(trace), count);
    }

    /** A profitable normal completion has at least two iterations; short dynamic loops retain the original. */
    private static Count count(ForStatement loop, JavaValueSourceSummary.Work work) {
        if (loop.initializers().size() != 1 || !(loop.initializers().getFirst() instanceof VariableDeclarationExpression initial)
                || initial.fragments().size() != 1 || !(initial.fragments().getFirst() instanceof VariableDeclarationFragment variable)
                || variable.getInitializer() == null || !Integer.valueOf(0).equals(variable.getInitializer().resolveConstantExpressionValue())
                || variable.resolveBinding() == null || !"int".equals(variable.resolveBinding().getType().getName()) //$NON-NLS-1$
                || !(loop.getExpression() instanceof InfixExpression bound) || bound.hasExtendedOperands()
                || bound.getOperator() != InfixExpression.Operator.LESS || !same(bound.getLeftOperand(), variable.resolveBinding())
                || loop.updaters().size() != 1 || !(loop.updaters().getFirst() instanceof PostfixExpression update)
                || update.getOperator() != PostfixExpression.Operator.INCREMENT || !same(update.getOperand(), variable.resolveBinding())) return null;
        Expression upper = bound.getRightOperand();
        boolean guarded;
        if (upper.resolveConstantExpressionValue() instanceof Integer fixed) {
            if (fixed < 2) return null;
            guarded = false;
        } else {
            IVariableBinding stable;
            if (upper instanceof SimpleName name && primitiveLocal(name) && name.resolveBinding() instanceof IVariableBinding binding
                    && "int".equals(binding.getType().getName())) stable = binding; //$NON-NLS-1$
            else if (upper instanceof QualifiedName length && "length".equals(length.getName().getIdentifier()) //$NON-NLS-1$
                    && length.getQualifier() instanceof SimpleName array && array.resolveBinding() instanceof IVariableBinding binding
                    && !binding.isField() && !binding.isRecovered() && binding.getType().isArray()) stable = binding;
            else return null;
            if (!stable.isEffectivelyFinal() && !Modifier.isFinal(stable.getModifiers())) return null;
            guarded = true;
        }
        if (guarded && knownShortBranch(loop, upper, work)) return null;
        loop.getBody().accept(new ASTVisitor() {
            @Override public boolean preVisit2(ASTNode node) {
                work.charge(1);
                if (node instanceof Assignment assignment && same(assignment.getLeftHandSide(), variable.resolveBinding())
                        || node instanceof PostfixExpression postfix && same(postfix.getOperand(), variable.resolveBinding())
                        || node instanceof PrefixExpression prefix && same(prefix.getOperand(), variable.resolveBinding())
                            && (prefix.getOperator() == PrefixExpression.Operator.INCREMENT || prefix.getOperator() == PrefixExpression.Operator.DECREMENT)) throw rejected();
                return true;
            }
        });
        return new Count(upper, guarded);
    }

    /** In particular, never recursively optimize the unchanged zero/one-iteration fallback. */
    private static boolean knownShortBranch(ForStatement loop, Expression upper, JavaValueSourceSummary.Work work) {
        for (ASTNode node = loop; node.getParent() != null && !(node instanceof MethodDeclaration) && !(node instanceof LambdaExpression); node = node.getParent()) {
            work.charge(4);
            if (node.getParent() instanceof IfStatement branch && branch.getElseStatement() == node
                    && branch.getExpression() instanceof InfixExpression guard && !guard.hasExtendedOperands()
                    && guard.getOperator() == InfixExpression.Operator.GREATER
                    && Integer.valueOf(1).equals(guard.getRightOperand().resolveConstantExpressionValue())
                    && upper.subtreeMatch(new ASTMatcher(), guard.getLeftOperand())
                    && boundBinding(upper) != null && boundBinding(upper).isEqualTo(boundBinding(guard.getLeftOperand()))) return true;
        }
        return false;
    }

    private static IBinding boundBinding(Expression upper) {
        if (upper instanceof SimpleName name) return name.resolveBinding();
        if (upper instanceof QualifiedName length && length.getQualifier() instanceof SimpleName array) return array.resolveBinding();
        return null;
    }

    /** Overapproximating optional reads is safe; no conditional or hidden write is admitted. */
    private static void reads(Expression expression, Local local, List<ScratchReuse.Access> trace, JavaValueSourceSummary.Work work) {
        if (expression == null) return;
        expression.accept(new ASTVisitor() {
            @Override public boolean preVisit2(ASTNode node) {
                work.charge(1);
                if (node instanceof Assignment || node instanceof PostfixExpression || node instanceof LambdaExpression
                        || node instanceof AnonymousClassDeclaration || node instanceof MethodReference || node instanceof SwitchExpression
                        || node instanceof PrefixExpression prefix && (prefix.getOperator() == PrefixExpression.Operator.INCREMENT
                            || prefix.getOperator() == PrefixExpression.Operator.DECREMENT)) throw rejected();
                return true;
            }
            @Override public boolean visit(ArrayAccess access) {
                if (same(access.getArray(), local.binding())) {
                    trace.add(ScratchReuse.Access.read(cell(access, local)));
                    return false;
                }
                return true;
            }
        });
    }

    private static String emit(String source, Source original, JavaPrivateArrayEvidence receipt) {
        String newline = source.contains("\r\n") ? "\r\n" : "\n"; //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
        String buffer = receipt.storageNames().getFirst();
        String array = original.local().variable().getName().getIdentifier();
        int declarationEnd = original.local().declaration().getStartPosition() + original.local().declaration().getLength();
        var changed = new StringBuilder(text(source, original.loop()));
        var resets = new StringBuilder();
        for (int cell : receipt.resetCells()) resets.append(newline).append(array).append('[').append(cell).append("] = 0;"); //$NON-NLS-1$
        changed.insert(declarationEnd - original.loop().getStartPosition(), resets);
        int offset = original.local().creation().getStartPosition() - original.loop().getStartPosition();
        changed.replace(offset, offset + original.local().creation().getLength(), buffer);
        String optimized = "{" + newline + "final " + receipt.elementType() + "[] " + buffer + " = new " + receipt.elementType() //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
                + "[" + receipt.cells() + "];" + newline + changed + newline + "}"; //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
        return original.count().guarded() ? "{" + newline + "if (" + text(source, original.count().bound()) + " > 1) " + optimized //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
                + " else {" + newline + text(source, original.loop()) + newline + "}" + newline + "}" : optimized; //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
    }

    static void verifyCombined(CompilationUnit before, CompilationUnit after, String source, String generated,
            MathematicalAnalysis.VerifiedRegion region, List<MathematicalAnalysis.Replacement> edits,
            MathCleanUpOptions options, JavaValueSourceSummary.Work work) {
        var receipt = region.privateArray();
        if (!options.privateArrayStorage() || receipt == null || receipt.kind() != JavaPrivateArrayEvidence.Kind.SCRATCH_REUSE
                || !receipt.sourceSha256().equals(MathematicalAnalysis.digest(source))) throw rejected();
        if (!(NodeFinder.perform(before, region.offset(), region.length()) instanceof ForStatement loop)) throw rejected();
        var original = admit(before, loop, options, work);
        if (original == null) throw rejected();
        int shift = 0;
        for (var edit : edits) {
            work.charge(1);
            if (edit.offset() < region.offset()) shift += edit.replacement().length() - edit.length();
        }
        int start = region.offset() + shift;
        if (!generated.regionMatches(start, region.replacement(), 0, region.replacement().length())) throw rejected();
        verify(original, after, start, region.replacement().length(), receipt, options, work);
    }

    /** Independently inspect the emitted Java envelope; the emitter is not called by this checker. */
    private static void verify(Source source, CompilationUnit after, int start, int length,
            JavaPrivateArrayEvidence receipt, MathCleanUpOptions options, JavaValueSourceSummary.Work work) {
        if (!source.local().binding().getKey().equals(receipt.arrayBinding()) || source.local().cells() != receipt.cells()
                || !source.local().elementType().equals(receipt.elementType()) || receipt.storageNames().size() != 1) throw rejected();
        var checked = ScratchReuseSdk.verify(new ScratchReuse.Plan(receipt.cells(), receipt.resetCells()),
                List.of(source.borrower()), work.allocate(allowance(source, work), options), work);
        if (checked.verified().isEmpty()) throw rejected();
        if (!(NodeFinder.perform(after, start, length) instanceof Block wrapper) || wrapper.getStartPosition() != start
                || wrapper.getLength() != length) throw rejected();
        var matcher = new ASTMatcher();
        Block envelope = wrapper;
        if (source.count().guarded()) {
            if (wrapper.statements().size() != 1 || !(wrapper.statements().getFirst() instanceof IfStatement branch)
                    || !(branch.getExpression() instanceof InfixExpression guard) || guard.hasExtendedOperands()
                    || guard.getOperator() != InfixExpression.Operator.GREATER
                    || !matcher.safeSubtreeMatch(source.count().bound(), guard.getLeftOperand())
                    || !(guard.getRightOperand() instanceof NumberLiteral one) || !Integer.valueOf(1).equals(one.resolveConstantExpressionValue())
                    || !(branch.getThenStatement() instanceof Block optimized) || !(branch.getElseStatement() instanceof Block fallback)
                    || fallback.statements().size() != 1 || !source.loop().subtreeMatch(matcher, fallback.statements().getFirst())) throw rejected();
            envelope = optimized;
        }
        if (envelope.statements().size() != 2) throw rejected();
        var buffer = local(envelope.statements().getFirst(), options);
        if (buffer == null || buffer.cells() != receipt.cells() || !buffer.elementType().equals(receipt.elementType())
                || !buffer.variable().getName().getIdentifier().equals(receipt.storageNames().getFirst())
                || !(envelope.statements().get(1) instanceof ForStatement loop) || !(loop.getBody() instanceof Block body)) throw rejected();
        work.charge(source.loop().getLength() + (long) envelope.getLength());
        if (!matcher.safeSubtreeListMatch(source.loop().initializers(), loop.initializers())
                || !matcher.safeSubtreeMatch(source.loop().getExpression(), loop.getExpression())
                || !matcher.safeSubtreeListMatch(source.loop().updaters(), loop.updaters())
                || body.statements().size() != source.body().statements().size() + receipt.resetCells().size()
                || !(body.statements().getFirst() instanceof VariableDeclarationStatement declaration)
                || !matcher.safeSubtreeMatch(source.local().declaration().getType(), declaration.getType())
                || !matcher.safeSubtreeListMatch(source.local().declaration().modifiers(), declaration.modifiers())
                || declaration.fragments().size() != 1) throw rejected();
        var alias = (VariableDeclarationFragment) declaration.fragments().getFirst();
        if (!matcher.safeSubtreeMatch(source.local().variable().getName(), alias.getName())
                || !matcher.safeSubtreeListMatch(source.local().variable().extraDimensions(), alias.extraDimensions())
                || !same(alias.getInitializer(), buffer.binding())) throw rejected();
        for (int i = 0; i < receipt.resetCells().size(); i++) {
            if (!(body.statements().get(i + 1) instanceof ExpressionStatement statement)
                    || !(statement.getExpression() instanceof Assignment reset) || reset.getOperator() != Assignment.Operator.ASSIGN
                    || !(reset.getLeftHandSide() instanceof ArrayAccess access) || !same(access.getArray(), alias.resolveBinding())
                    || !Integer.valueOf(receipt.resetCells().get(i)).equals(access.getIndex().resolveConstantExpressionValue())
                    || !(reset.getRightHandSide() instanceof NumberLiteral zero) || !Integer.valueOf(0).equals(zero.resolveConstantExpressionValue())) throw rejected();
        }
        if (!matcher.safeSubtreeListMatch(source.body().statements().subList(1, source.body().statements().size()),
                body.statements().subList(1 + receipt.resetCells().size(), body.statements().size()))) throw rejected();
        int[] bufferUses = {0};
        envelope.accept(new ASTVisitor() {
            @Override public boolean preVisit2(ASTNode node) { work.charge(1); return true; }
            @Override public boolean visit(SimpleName name) {
                if (buffer.binding().isEqualTo(name.resolveBinding())) bufferUses[0]++;
                return true;
            }
        });
        if (bufferUses[0] != 2) throw rejected();
    }

    private static long allowance(Source source, JavaValueSourceSummary.Work work) {
        long required = 128L + 32L * source.local().cells() + 8L * source.borrower().accesses().size();
        if (required > work.remaining() / 2) throw new JavaValueSourceSummary.WorkLimitExceeded();
        return required;
    }
}
