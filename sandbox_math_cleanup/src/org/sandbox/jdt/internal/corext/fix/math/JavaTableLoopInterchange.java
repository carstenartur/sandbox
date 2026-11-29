/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.internal.corext.fix.math;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.jdt.core.dom.*;

import de.regelsuche.ast.iteration.TableXorReduction.Axis;
import de.regelsuche.ast.iteration.TableXorReduction.Storage;
import de.regelsuche.math.algorithms.iteration.TableXorLoopInterchange.Plan;
import de.regelsuche.sdk.optimization.iteration.TableXorReductionSdk;

/** Lower a checked change in reduction storage to Java, with an explicit caller contract and guarded original fallback. */
public final class JavaTableLoopInterchange {
    private JavaTableLoopInterchange() { }

    public record Evidence(JavaByteTableAccumulation source, Plan plan) {
        public Evidence {
            require(!source.transposedLookup());
            require(TableXorReductionSdk.verifyLoopInterchange(TableXorReductionSdk.describe(source.loopOrder(), source.storage()), plan));
            require(plan.target().order().equals(List.of(Axis.INPUT, Axis.OUTPUT, Axis.POSITION)));
        }

        @com.fasterxml.jackson.annotation.JsonProperty public String callerContract() { return MathCleanUpOptions.TABLE_LOOP_CONTRACT; }
    }

    // Typed holes denote the four source matrix bindings and side-effect-free int bounds. All other
    // identifiers beginning with '$' are fresh locals. The fallback hole is the original statement.
    // The guarded path never allocates, catches exceptions, or modifies a byte before the guard finishes.
    private static final String TEMPLATE = """
            {
                // Input, coefficient and lookup arrays must stay stable; the output matrix and rows require exclusive access.
                int $tableEnd = $end;
                boolean $tableSafe = $from >= 0 && $tableEnd > $from && $ins > 0 && $outs > 0 && $tableEnd - $from >= $outs
                        && java.util.Objects.nonNull($input) && $input.length >= $ins && java.util.Objects.nonNull($output) && $output.length >= $outs
                        && java.util.Objects.nonNull($coeff) && $coeff.length >= $outs && java.util.Objects.nonNull($table);
                for (int $tableO = 0; $tableSafe && $tableO < $outs; ++$tableO) {
                    byte[] $destRow = $output[$tableO];
                    byte[] $coefRow = $coeff[$tableO];
                    $tableSafe = java.util.Objects.nonNull($destRow) && $destRow.length >= $tableEnd && java.util.Objects.nonNull($coefRow) && $coefRow.length >= $ins;
                    for (int $tablePeer = 0; $tableSafe && $tablePeer < $outs; ++$tablePeer) {
                        $tableSafe = $destRow != $coeff[$tablePeer] && ($tablePeer == $tableO || $destRow != $output[$tablePeer]);
                    }
                    for (int $tableI = 0; $tableSafe && $tableI < $ins; ++$tableI) {
                        byte[] $inputRow = $input[$tableI];
                        int $lookup = $coefRow[$tableI] & 255;
                        $tableSafe = java.util.Objects.nonNull($inputRow) && $inputRow.length >= $tableEnd && $inputRow != $destRow
                                && $lookup < $table.length && java.util.Objects.nonNull($table[$lookup]) && $table[$lookup].length >= 256;
                        for (int $tablePeer = 0; $tableSafe && $tablePeer < $outs; ++$tablePeer) {
                            $tableSafe = $table[$lookup] != $output[$tablePeer];
                        }
                    }
                }
                if ($tableSafe) {
                    byte[] $initialRow = $input[0];
                    for (int $tableO = 0; $tableO < $outs; ++$tableO) {
                        byte[] $destRow = $output[$tableO];
                        byte[] $lookupRow = $table[$coeff[$tableO][0] & 255];
                        for (int $tableP = $from; $tableP < $tableEnd; ++$tableP) {
                            $destRow[$tableP] = $lookupRow[$initialRow[$tableP] & 255];
                        }
                    }
                    for (int $tableI = 1; $tableI < $ins; ++$tableI) {
                        byte[] $inputRow = $input[$tableI];
                        for (int $tableO = 0; $tableO < $outs; ++$tableO) {
                            byte[] $destRow = $output[$tableO];
                            byte[] $lookupRow = $table[$coeff[$tableO][$tableI] & 255];
                            for (int $tableP = $from; $tableP < $tableEnd; ++$tableP) {
                                $destRow[$tableP] ^= $lookupRow[$inputRow[$tableP] & 255];
                            }
                        }
                    }
                } else {
                    $original();
                }
            }"""; //$NON-NLS-1$

    private static final Pattern HOLE = Pattern.compile("\\$[a-zA-Z]+(?:\\(\\);)?"); //$NON-NLS-1$
    private record Source(List<Statement> statements, Map<String, Expression> arguments) { }

    static void optimize(CompilationUnit unit, String source, MathCleanUpOptions options, IProgressMonitor monitor,
            int selection, int selectionLength, Map<String, String> compiler, MathematicalAnalysis.SourceEnvironment env,
            List<JavaByteTableAccumulation> regions, List<MathematicalAnalysis.Replacement> edits,
            List<MathematicalAnalysis.VerifiedRegion> verified, List<MathematicalAnalysis.Diagnostic> diagnostics, JavaValueSourceSummary.Work work) {
        for (var region : regions) {
            int start = region.sourceStart(), length = region.sourceLength();
            if (selection >= 0 && (selection > start || (long) selection + selectionLength < (long) start + length)) continue;
            if (edits.stream().anyMatch(e -> start < (long) e.offset() + e.length() && e.offset() < (long) start + length)) continue;
            try {
                // Reordering must preserve the concrete orientation even for a mutated, asymmetric table.
                if (region.transposedLookup()) continue;
                var model = TableXorReductionSdk.describe(region.loopOrder(), region.storage());
                var plan = TableXorReductionSdk.contiguousPositionPlan(model);
                if (plan.isEmpty()) continue;
                work.charge(2L * source.length() + unit.getCommentList().size() + TEMPLATE.length());
                if (containsComment(unit, start, length)) continue;
                Source context = source(unit, region, work);
                if (isVerifiedFallback(context, work)) continue;
                var evidence = new Evidence(region, plan.get());
                String original = source.substring(start, start + length);
                String replacement = render(unit, source, context, original);
                var sourcePlan = JavaSourceRewritePlan.replaceStatementRange(unit, source, context.statements(), replacement);
                var generated = source.substring(0, start) + replacement + source.substring(start + length);
                var after = MathematicalAnalysis.checkGeneratedSource(unit, source, generated, compiler, options.targetJava(), monitor, env,
                        GeneratedSourceDiagnostics.edits(sourcePlan));
                replay(unit, after, evidence, start, replacement.length(), work);
                edits.add(new MathematicalAnalysis.Replacement(start, length, replacement,
                        "Traverse byte positions contiguously after checking row bounds and disjointness")); //$NON-NLS-1$
                verified.add(new MathematicalAnalysis.VerifiedRegion(start, length, null, null, original, replacement,
                        null, sourcePlan, null, null, null, null, null, null, null, null, null, null, evidence));
            } catch (JavaValueSourceSummary.DeadlineExceeded expired) { throw expired; }
            catch (IllegalArgumentException outsideFragment) {
                diagnostics.add(new MathematicalAnalysis.Diagnostic("TABLE_LOOP_INTERCHANGE_UNAVAILABLE", //$NON-NLS-1$
                        outsideFragment.getMessage(), start, length, MathematicalAnalysis.Stage.PROOF));
            }
        }
    }

    private static boolean containsComment(CompilationUnit unit, int start, int length) {
        for (Object item : unit.getCommentList()) {
            int position = ((Comment) item).getStartPosition();
            if (position >= start && position < start + length) return true;
        }
        return false;
    }

    private static Source source(CompilationUnit unit, JavaByteTableAccumulation region, JavaValueSourceSummary.Work work) {
        if (region.storage() == Storage.FIRST_STORE_THEN_XOR) {
            var split = JavaSplitTableAccumulation.at(unit, region, work).orElseThrow(JavaTableLoopInterchange::invalid);
            return new Source(split.statements(), Map.of("$from", split.from(), "$end", split.end(), "$ins", split.inputCount(), //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
                    "$outs", split.outputCount(), "$input", split.arrays().get(JavaByteTableAccumulation.ArrayRole.INPUT), //$NON-NLS-1$ //$NON-NLS-2$
                    "$output", split.arrays().get(JavaByteTableAccumulation.ArrayRole.OUTPUT), "$coeff", split.arrays().get(JavaByteTableAccumulation.ArrayRole.COEFFICIENT), //$NON-NLS-1$ //$NON-NLS-2$
                    "$table", split.arrays().get(JavaByteTableAccumulation.ArrayRole.TABLE))); //$NON-NLS-1$
        }
        Map<String, Expression> args = new HashMap<>();
        ForStatement root = null;
        for (int index = 0; index < region.loops().size(); ++index) {
            var loop = region.loops().get(index);
            if (!(NodeFinder.perform(unit, loop.sourceStart(), loop.sourceLength()) instanceof ForStatement stmt)
                    || !(stmt.getExpression() instanceof InfixExpression condition)) throw invalid();
            if (index == 0) root = stmt;
            var init = (VariableDeclarationExpression) stmt.initializers().getFirst();
            var counter = (VariableDeclarationFragment) init.fragments().getFirst();
            require(binding(counter.getName()).getKey().equals(loop.counterBinding()));
            switch (region.loopOrder().get(index)) {
                case POSITION -> { args.put("$from", counter.getInitializer()); args.put("$end", condition.getRightOperand()); } //$NON-NLS-1$ //$NON-NLS-2$
                case INPUT -> args.put("$ins", simpleBound(condition)); //$NON-NLS-1$
                case OUTPUT -> args.put("$outs", simpleBound(condition)); //$NON-NLS-1$
            }
        }
        require(root != null);
        Map<String, String> holes = Map.of(region.arrayBindings().get(JavaByteTableAccumulation.ArrayRole.TABLE), "$table", //$NON-NLS-1$
                region.arrayBindings().get(JavaByteTableAccumulation.ArrayRole.COEFFICIENT), "$coeff", //$NON-NLS-1$
                region.arrayBindings().get(JavaByteTableAccumulation.ArrayRole.INPUT), "$input", //$NON-NLS-1$
                region.arrayBindings().get(JavaByteTableAccumulation.ArrayRole.OUTPUT), "$output"); //$NON-NLS-1$
        root.accept(new ASTVisitor() {
            @Override public boolean visit(SimpleName name) {
                if (name.resolveBinding() instanceof IVariableBinding variable && !variable.isRecovered()) {
                    String hole = holes.get(variable.getVariableDeclaration().getKey());
                    if (hole != null) args.putIfAbsent(hole, name);
                }
                return true;
            }
        });
        require(args.size() == 8);
        return new Source(List.of(root), Map.copyOf(args));
    }

    private static SimpleName simpleBound(InfixExpression test) {
        if (!(test.getRightOperand() instanceof SimpleName name) || !binding(name).isParameter()) throw invalid();
        return name;
    }

    private static IVariableBinding binding(SimpleName name) {
        if (!(name.resolveBinding() instanceof IVariableBinding var) || var.isRecovered() || var.isField()) throw invalid();
        return var.getVariableDeclaration();
    }

    private static String render(CompilationUnit unit, String source, Source context, String original) {
        Set<String> used = new HashSet<>();
        unit.accept(new ASTVisitor() {
            @Override public boolean visit(SimpleName name) { used.add(name.getIdentifier()); return true; }
        });
        int start = context.statements().getFirst().getStartPosition();
        String prefix = source.substring(source.lastIndexOf('\n', start) + 1, start);
        String indent = prefix.isBlank() ? prefix : ""; //$NON-NLS-1$
        String lineBreak = source.contains("\r\n") ? "\r\n" : "\n"; //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
        Map<String, String> substitutions = new HashMap<>();
        for (var arg : context.arguments().entrySet()) {
            var node = arg.getValue();
            substitutions.put(arg.getKey(), source.substring(node.getStartPosition(), node.getStartPosition() + node.getLength()));
        }
        // Insert the fallback after indentation so the original source bytes (including CRLF) are preserved.
        substitutions.put("$original();", original); //$NON-NLS-1$
        String formatted = TEMPLATE.replace("\n", lineBreak + indent); //$NON-NLS-1$
        return HOLE.matcher(formatted).replaceAll(match -> Matcher.quoteReplacement(substitutions.computeIfAbsent(match.group(),
                k -> fresh(k.substring(1), used))));
    }

    private static String fresh(String stem, Set<String> used) {
        String name = stem;
        for (int suffix = 2; !used.add(name); ++suffix) name = stem + suffix;
        return name;
    }

    /** Match the parsed output against the fixed audited kernel, bind each typed hole to its original declaration,
     * and check the original statement on the fallback branch. The renderer's text and choices of local names
     * are not inputs to this check. The same replay runs again after combining edits to the compilation unit. */
    static void replay(CompilationUnit before, CompilationUnit after, Evidence evidence, int start, int length,
            JavaValueSourceSummary.Work work) {
        var actual = NodeFinder.perform(after, start, length);
        require(actual instanceof Block && matches(source(before, evidence.source(), work), actual, work));
    }

    static boolean isVerifiedFallback(CompilationUnit unit, ForStatement root, JavaByteTableAccumulation region,
            JavaValueSourceSummary.Work work) {
        if (!isInElse(root)) return false;
        try { return isVerifiedFallback(source(unit, region, work), work); }
        catch (JavaValueSourceSummary.DeadlineExceeded expired) { throw expired; }
        catch (IllegalArgumentException unsupported) { return false; }
    }

    private static boolean isInElse(Statement start) {
        return start.getParent() instanceof Block fallback && fallback.getParent() instanceof IfStatement branch
                && branch.getElseStatement() == fallback && branch.getParent() instanceof Block;
    }

    private static boolean isVerifiedFallback(Source source, JavaValueSourceSummary.Work work) {
        var first = source.statements().getFirst();
        if (!isInElse(first)) return false;
        var fallback = (Block) first.getParent();
        if (!source.statements().equals(fallback.statements())) return false;
        return matches(source, fallback.getParent().getParent(), work);
    }

    private static boolean matches(Source source, ASTNode actual, JavaValueSourceSummary.Work work) {
        ASTParser parser = ASTParser.newParser(AST.getJLSLatest());
        parser.setKind(ASTParser.K_STATEMENTS);
        parser.setSource(TEMPLATE.toCharArray());
        var outer = (Block) parser.createAST(null);
        require(outer.statements().size() == 1);
        var seenNames = new HashMap<String, String>();
        var localNames = new HashSet<String>();
        var sourceNames = new HashSet<String>();
        source.arguments().values().forEach(expr -> expr.accept(new ASTVisitor() {
            @Override public boolean visit(SimpleName name) { sourceNames.add(name.getIdentifier()); return true; }
        }));
        ASTMatcher matcher = new ASTMatcher(true) {
            @Override public boolean match(MethodInvocation pattern, Object other) {
                // A source variable named 'java' could shadow the qualified name. Only the
                // specified JDK null predicate is permitted in the effect-free guard.
                if (!(other instanceof MethodInvocation call) || call.resolveMethodBinding() == null) return false;
                var method = call.resolveMethodBinding().getMethodDeclaration();
                return method.getName().equals("nonNull") && Modifier.isStatic(method.getModifiers()) //$NON-NLS-1$
                        && method.getDeclaringClass().getQualifiedName().equals("java.util.Objects") //$NON-NLS-1$
                        && method.getParameterTypes().length == 1 && method.getParameterTypes()[0].getQualifiedName().equals("java.lang.Object") //$NON-NLS-1$
                        && super.match(pattern, other);
            }
            @Override public boolean match(Block pattern, Object other) {
                if (pattern.statements().size() == 1 && pattern.statements().getFirst() instanceof ExpressionStatement statement
                        && statement.getExpression() instanceof MethodInvocation call && "$original".equals(call.getName().getIdentifier())) { //$NON-NLS-1$
                    if (!(other instanceof Block fallback) || fallback.statements().size() != source.statements().size()) return false;
                    for (int i = 0; i < source.statements().size(); ++i)
                        if (!source.statements().get(i).subtreeMatch(new ASTMatcher(true), fallback.statements().get(i))) return false;
                    return true;
                }
                return super.match(pattern, other);
            }
            @Override public boolean match(SimpleName pattern, Object other) {
                work.charge(1);
                String key = pattern.getIdentifier();
                var argument = source.arguments().get(key);
                if (argument != null) return argument.subtreeMatch(new ASTMatcher() {
                    @Override public boolean match(SimpleName expected, Object candidate) {
                        return candidate instanceof SimpleName name && binding(expected).getKey().equals(binding(name).getKey());
                    }
                }, other);
                if (!key.startsWith("$")) return super.match(pattern, other); //$NON-NLS-1$
                if (!(other instanceof SimpleName name)) return false;
                binding(name);
                String id = name.getIdentifier();
                String known = seenNames.putIfAbsent(key, id);
                return known == null ? !sourceNames.contains(id) && localNames.add(id) : known.equals(id);
            }
        };
        return ((Statement) outer.statements().getFirst()).subtreeMatch(matcher, actual);
    }

    private static void require(boolean test) { if (!test) throw invalid(); }
    private static IllegalArgumentException invalid() { return new IllegalArgumentException("TABLE_LOOP_INTERCHANGE_REPLAY_DIFFERS"); } //$NON-NLS-1$
}
