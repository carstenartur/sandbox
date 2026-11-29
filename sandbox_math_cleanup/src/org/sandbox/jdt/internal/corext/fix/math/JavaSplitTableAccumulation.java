/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.internal.corext.fix.math;

import static org.sandbox.jdt.internal.corext.fix.math.JavaByteTableAccumulation.require;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.eclipse.jdt.core.ISourceRange;
import org.eclipse.jdt.core.dom.*;
import org.sandbox.jdt.internal.corext.fix.math.JavaByteTableAccumulation.ArrayRole;
import org.sandbox.jdt.internal.corext.fix.math.JavaByteTableAccumulation.Loop;
import org.sandbox.jdt.internal.corext.fix.math.JavaByteTableAccumulation.Projection;

import de.regelsuche.ast.iteration.TableXorReduction.Axis;
import de.regelsuche.ast.iteration.TableXorReduction.Storage;

/** A store for input zero followed by XOR stores for inputs one through n-1. */
record JavaSplitTableAccumulation(JavaByteTableAccumulation evidence, List<Statement> statements,
        Map<ArrayRole, Expression> arrays, Expression inputCount, Expression outputCount, Expression from, Expression end) {
    JavaSplitTableAccumulation {
        statements = List.copyOf(statements);
        arrays = Map.copyOf(arrays);
    }

    boolean transposed() { return evidence.transposedLookup(); }

    static List<JavaSplitTableAccumulation> find(Iterable<Block> seeds, CompilationUnit unit, String digest,
            int selection, int length, List<? extends ISourceRange> protectedRanges, JavaValueSourceSummary.Work work) {
        for (var problem : unit.getProblems()) if (problem.isError()) return List.of();
        var regions = new ArrayList<JavaSplitTableAccumulation>();
        for (var seed : seeds) {
            var parent = (Block) seed.getParent();
            var statements = parent.statements();
            try {
                work.charge(1L + statements.size());
                int i = statements.indexOf(seed);
                if (i + 1 >= statements.size() || !(statements.get(i + 1) instanceof ForStatement tail)) continue;
                var region = project(digest, parent, i, seed, tail, work);
                int start = region.evidence.sourceStart(), span = region.evidence.sourceLength();
                if (selection >= 0 && !overlap(start, span, selection, Math.max(1, length))) continue;
                if (protectedRanges.stream().noneMatch(p -> overlap(start, span, p.getOffset(), p.getLength()))) {
                    regions.add(region);
                }
            } catch (JavaByteTableAccumulation.Unsupported outsideFragment) { /* keep scanning */ }
            catch (JavaValueSourceSummary.DeadlineExceeded expired) { throw expired; }
            catch (IllegalArgumentException exhausted) { break; }
        }
        return List.copyOf(regions);
    }

    /** Reconstruct an emitted receipt from its original source location without repeating whole-file discovery. */
    static Optional<JavaSplitTableAccumulation> at(CompilationUnit unit, JavaByteTableAccumulation expected,
            JavaValueSourceSummary.Work work) {
        int offset = expected.sourceStart();
        ASTNode node = new NodeFinder(unit, offset, 1).getCoveringNode();
        for (; node != null && node.getStartPosition() == offset; node = node.getParent()) {
            work.charge(1);
            Block seed;
            if (node instanceof ForStatement loop && loop.getBody() instanceof Block body
                    && body.statements().size() >= 2 && body.statements().get(body.statements().size() - 2) instanceof Block candidate) {
                seed = candidate;
            } else if (node instanceof Block candidate && candidate.getParent() instanceof Block) {
                seed = candidate;
            } else continue;
            var parent = (Block) seed.getParent();
            work.charge(1L + parent.statements().size());
            int index = parent.statements().indexOf(seed);
            if (index + 1 >= parent.statements().size() || !(parent.statements().get(index + 1) instanceof ForStatement tail)) continue;
            try {
                var checked = project(expected.sourceSha256(), parent, index, seed, tail, work);
                if (checked.evidence().equals(expected)) return Optional.of(checked);
            } catch (JavaByteTableAccumulation.Unsupported outsideFragment) { /* another node may begin at this offset */ }
        }
        return Optional.empty();
    }

    private static boolean overlap(int a, int an, int b, int bn) { return a < (long) b + bn && b < (long) a + an; }

    private static JavaSplitTableAccumulation project(String digest, Block parent, int seedIndex, Block seed,
            ForStatement tail, JavaValueSourceSummary.Work work) {
        int nested = tailDepth(tail);
        require(nested == 2 || nested == 3);
        var initial = new Phase(work);
        var remainder = new Phase(work);
        List<Statement> region;
        if (nested == 2) {
            require(parent.getParent() instanceof ForStatement && seedIndex + 2 == parent.statements().size());
            var outer = (ForStatement) parent.getParent();
            initial.enter(outer);
            remainder.enter(outer);
            for (Object statement : parent.statements().subList(0, seedIndex)) {
                require(statement instanceof VariableDeclarationStatement);
                initial.projection.splitAlias((VariableDeclarationStatement) statement, 1);
                remainder.projection.splitAlias((VariableDeclarationStatement) statement, 1);
            }
            region = List.of(outer);
        } else {
            region = List.of(seed, tail);
        }

        int start = region.getFirst().getStartPosition();
        int span = region.getLast().getStartPosition() + region.getLast().getLength() - start;
        var tailInput = remainder.enter(tail);
        require(JavaByteTableAccumulation.one(tailInput.start()));
        remainder.body((Block) tail.getBody(), false);
        var info = remainder.projection.describe(digest, start, span, tailInput.counterBinding(), Storage.FIRST_STORE_THEN_XOR);
        require(!seed.statements().isEmpty() && seed.statements().getFirst() instanceof VariableDeclarationStatement);
        var seedDeclaration = (VariableDeclarationStatement) seed.statements().getFirst();
        String seedInput = initial.projection.enterSeed(seedDeclaration, tailInput);
        initial.statements(seed.statements().subList(1, seed.statements().size()), true);
        var first = initial.projection.describe(digest, start, span, seedInput, Storage.FIRST_STORE_THEN_XOR);

        require(info.loopOrder().size() == 3 && info.loopOrder().equals(first.loopOrder())
                && info.arrayBindings().equals(first.arrayBindings()) && info.transposedLookup() == first.transposedLookup());
        for (int i = 0; i < 3; ++i) {
            var head = first.loops().get(i);
            var next = info.loops().get(i);
            require(head.endExclusive().equals(next.endExclusive())
                    && (info.loopOrder().get(i) == Axis.INPUT || head.start().equals(next.start())));
        }
        // Declarations before both phases execute only once. Their reads already appear in the seed trace.
        var schedule = new ArrayList<>(first.accessSchedule());
        info.accessSchedule().stream().filter(access -> access.sourceStart() >= tail.getStartPosition()).forEach(schedule::add);
        var evidence = new JavaByteTableAccumulation(digest, start, span, info.loopOrder(), info.storage(),
                info.loops(), info.arrayBindings(), schedule, info.transposedLookup());

        var matrices = new EnumMap<ArrayRole, Expression>(ArrayRole.class);
        ASTVisitor collect = new ASTVisitor() {
            @Override public boolean visit(SimpleName name) {
                work.charge(1);
                if (name.resolveBinding() instanceof IVariableBinding v && !v.isRecovered()) {
                    var key = v.getVariableDeclaration().getKey();
                    for (var entry : info.arrayBindings().entrySet()) {
                        if (entry.getValue().equals(key)) matrices.putIfAbsent(entry.getKey(), name);
                    }
                }
                return true;
            }
        };
        region.forEach(s -> s.accept(collect));
        require(matrices.size() == ArrayRole.values().length);
        ForStatement position = remainder.nodes.get(info.loopOrder().indexOf(Axis.POSITION));
        ForStatement output = remainder.nodes.get(info.loopOrder().indexOf(Axis.OUTPUT));
        var variable = (VariableDeclarationExpression) position.initializers().getFirst();
        var from = ((VariableDeclarationFragment) variable.fragments().getFirst()).getInitializer();
        return new JavaSplitTableAccumulation(evidence, region, matrices, upper(tail), upper(output), from, upper(position));
    }

    private static Expression upper(ForStatement loop) { return ((InfixExpression) loop.getExpression()).getRightOperand(); }

    private static int tailDepth(ForStatement root) {
        int count = 1;
        while (root.getBody() instanceof Block body && !body.statements().isEmpty()
                && body.statements().getLast() instanceof ForStatement child && count < 4) {
            root = child;
            ++count;
        }
        return count;
    }

    private static final class Phase {
        private final Projection projection;
        private final List<ForStatement> nodes = new ArrayList<>();
        private final JavaValueSourceSummary.Work work;

        Phase(JavaValueSourceSummary.Work work) {
            this.work = work;
            projection = new Projection(work);
        }

        Loop enter(ForStatement loop) {
            require(nodes.size() < 3);
            nodes.add(loop);
            return projection.enterLoop(loop);
        }

        void body(Block block, boolean initial) { statements(block.statements(), initial); }

        void statements(List<?> statements, boolean initial) {
            require(!statements.isEmpty());
            int depth = nodes.size();
            for (Object statement : statements.subList(0, statements.size() - 1)) {
                work.charge(1);
                require(statement instanceof VariableDeclarationStatement);
                projection.splitAlias((VariableDeclarationStatement) statement, depth);
            }
            Object last = statements.getLast();
            if (last instanceof ForStatement child) {
                enter(child);
                body((Block) child.getBody(), initial);
            } else {
                require(last instanceof ExpressionStatement && ((ExpressionStatement) last).getExpression() instanceof Assignment);
                projection.splitStore((Assignment) ((ExpressionStatement) last).getExpression(), initial, depth);
            }
        }
    }
}
