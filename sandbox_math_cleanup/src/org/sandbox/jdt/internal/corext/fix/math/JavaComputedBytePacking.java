/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.internal.corext.fix.math;

import static org.sandbox.jdt.internal.corext.fix.math.JavaByteFieldContract.*;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.jdt.core.dom.*;
import de.regelsuche.math.algorithms.iteration.BinaryFieldArithmetic;
import de.regelsuche.math.algorithms.iteration.IterationLimits;
import de.regelsuche.sdk.optimization.*;
import de.regelsuche.sdk.optimization.iteration.BinaryFieldSdk;

/** Guarded eight-lane realization of source-proved computed field products. */
final class JavaComputedBytePacking {
    private static final String SCHEMA = "computed-byte-packing/1"; //$NON-NLS-1$
    private static final String SYNDROMES = """
        for (int row = 0; row < 2 * rows; row++) {
            int accumulator = output[row] ^ Unsigned.octet(input[0]);
            for (int column = 1; column < count; column++) {
                accumulator ^= Arithmetic.multiply(Unsigned.octet(input[column]), coefficients[row][column - 1]);
            }
            output[row] = accumulator;
        }
        """;
    private static final String SEED = """
        for (int column = 0; column < upper - lower; column++) {
            output[column] = (byte) Arithmetic.multiply(scalar, coefficients[column]);
        }
        """;
    private static final String SHIFT = """
        for (int column = 0; column < upper - lower; column++) {
            byte next = output[column];
            output[column] = (byte) (previous ^ Arithmetic.multiply(scalar, coefficients[column]));
            previous = next;
        }
        """;
    private enum Kind { SYNDROMES, SEED, SHIFT }
    private record Site(ForStatement loop, Match match, Kind kind) {
        String name(String key) { return match.get(key).getName(); }
    }
    private record Change(int start, int length, String source) { }
    private record Kernel(String call, BinaryFieldArithmetic.Verified field, IMethodBinding external) { }
    private record Emission(String source, List<Site> sites, List<Kernel> kernels) { }
    private JavaComputedBytePacking() { }

    static void optimize(CompilationUnit ast, String source, MathCleanUpOptions options, IProgressMonitor monitor,
            int selected, int selectedLength, Map<String, String> compiler, MathematicalAnalysis.SourceEnvironment environment,
            List<MathematicalAnalysis.Replacement> edits, List<MathematicalAnalysis.VerifiedRegion> evidence,
            List<MathematicalAnalysis.Diagnostic> diagnostics, JavaValueSourceSummary.Work work) {
        if (!options.computedBytePacking() || !options.kinds().contains(NumericKind.BYTE) || !options.kinds().contains(NumericKind.INT)) return;
        JavaSourceContext.valueWork(ast, work);
        try {
            for (Object value : ast.types()) {
                if (!(value instanceof TypeDeclaration owner)) continue;
                int start = owner.getStartPosition(), length = owner.getLength();
                if (edits.stream().anyMatch(edit -> overlap(start, length, edit.offset(), edit.length()))) continue;
                var emission = derive(ast, source, owner, selected, selectedLength, null, options, work);
                if (emission == null) continue;
                String original = text(source, owner), replacement = emission.source();
                String generated = source.substring(0, start) + replacement + source.substring(start + length);
                work.charge(generated.length());
                var after = MathematicalAnalysis.checkGeneratedSource(ast, source, generated, compiler,
                    options.targetJava(), monitor, environment, start, length, replacement.length());
                require(after.findDeclaringNode(owner.resolveBinding().getKey()) instanceof TypeDeclaration);
                // Every emitted name is resolved; helpers cannot be rebound to a foreign or virtual operation.
                verifyBindings((TypeDeclaration) after.findDeclaringNode(owner.resolveBinding().getKey()), work);
                verifyKernels(after, (TypeDeclaration) after.findDeclaringNode(owner.resolveBinding().getKey()), emission.kernels(), work);
                var empty = new SourceEvaluationTrace(List.of());
                var proof = new VerificationEvidence(SCHEMA, ComputationOptimizer.SEMANTICS_REVISION,
                    "exhaustive-byte-product-and-lane-projection/1", "guarded-computed-byte-source/1", //$NON-NLS-1$ //$NON-NLS-2$
                    JavaComputationTask.hash(original), JavaComputationTask.hash(replacement), JavaComputationTask.hash(original),
                    JavaComputationTask.hash(MathCleanUpOptions.COMPUTED_BYTE_PACKING_CONTRACT), options.safety(), CheckedPolicy.NONE,
                    new RuntimeObligations(RuntimeObligations.GuardKind.NONE, empty, empty, false, false, false, 0, 0),
                    List.of("COMPLETE_BYTE_PRODUCT_ORACLE", "SOURCE_INPUT_MASKS", "DISJOINT_BYTE_LANES", "BOUNDS_ALIAS_AND_ORDERED_TAIL"), work.used); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
                var anchors = new ArrayList<JavaSourceRewritePlan.Node>();
                for (Site site : emission.sites()) anchors.add(new JavaSourceRewritePlan.Node("computedPacking" + anchors.size(), //$NON-NLS-1$
                    site.loop().getStartPosition(), site.loop().getLength(), ASTNode.FOR_STATEMENT, "", JavaComputationTask.hash(text(source, site.loop())))); //$NON-NLS-1$
                var plan = new JavaSourceRewritePlan("Source.java", JavaComputationTask.hash(source), source.length(), start, length, //$NON-NLS-1$
                    anchors, List.of(), Map.of(), List.of(new JavaSourceRewritePlan.Change(start, length, JavaComputationTask.hash(original), replacement)));
                edits.add(new MathematicalAnalysis.Replacement(start, length, replacement, MathCleanUpOptions.COMPUTED_BYTE_PACKING_CONTRACT));
                evidence.add(new MathematicalAnalysis.VerifiedRegion(start, length, proof, null, original, replacement, null, plan));
            }
        } catch (JavaValueSourceSummary.DeadlineExceeded expired) { throw expired; }
        catch (IllegalArgumentException unavailable) {
            diagnostics.add(new MathematicalAnalysis.Diagnostic("COMPUTED_BYTE_PACKING_UNAVAILABLE", unavailable.getMessage(), //$NON-NLS-1$
                0, source.length(), MathematicalAnalysis.Stage.SOURCE));
        } finally { JavaSourceContext.valueWork(ast, null); }
    }

    private static Emission derive(CompilationUnit ast, String source, TypeDeclaration owner, int selected, int selectedLength, List<Integer> allowed,
            MathCleanUpOptions options, JavaValueSourceSummary.Work work) {
        var sites = new ArrayList<Site>(); var names = new HashSet<String>();
        owner.accept(new ASTVisitor() {
            @Override public boolean preVisit2(ASTNode node) { work.charge(1); return true; }
            @Override public boolean visit(SimpleName name) { names.add(name.getIdentifier()); return true; }
            @Override public boolean visit(ForStatement loop) {
                if (selected >= 0 && !overlap(loop.getStartPosition(), loop.getLength(), selected, Math.max(1, selectedLength))) return true;
                if (allowed != null && !allowed.contains(loop.getStartPosition())) return true;
                var site = inspect(loop, owner, work);
                if (site != null) sites.add(site);
                return site == null;
            }
        });
        if (sites.isEmpty()) return null;
        var fields = new HashMap<String, JavaComputedByteField.Proof>();
        var helpers = new HashMap<Integer, Kernel>();
        var changes = new ArrayList<Change>(); var members = new StringBuilder();
        for (Site site : sites) {
            var multiplication = (IMethodBinding) site.match().get("multiply"); //$NON-NLS-1$
            var proof = fields.get(multiplication.getKey());
            if (proof == null) {
                proof = JavaComputedByteField.prove(ast, multiplication, options, work);
                var budget = work.allocate(Math.min(100_000, work.remaining()), options);
                require(BinaryFieldSdk.preparePacked(proof.field(), 8, new IterationLimits(budget.maximumWork(), 32, budget.timeoutMillis()),
                    () -> work.token().isCancelled()).verified().isPresent());
                fields.put(multiplication.getKey(), proof);
            }
            if (site.kind() == Kind.SYNDROMES) JavaComputedByteField.unsigned(ast, (IMethodBinding) site.match().get("octet"), work); //$NON-NLS-1$
            int modulus = proof.field().plan().modulus();
            Kernel kernel = helpers.get(modulus);
            if (kernel == null) {
                var existing = JavaPackedByteKernel.find(ast, proof, work);
                String call = existing == null ? unique("mathPackedByteProduct", names, work) //$NON-NLS-1$
                    : existing.getDeclaringClass().getQualifiedName() + "." + existing.getName(); //$NON-NLS-1$
                kernel = new Kernel(call, proof.field(), existing);
                helpers.put(modulus, kernel);
                if (existing == null) members.append(helper(call, modulus));
            }
            String prefix = unique("mathPacked", names, work); //$NON-NLS-1$
            while (hasPrefix(names, prefix, prefix, work)) { work.charge(1L + prefix.length()); prefix += "_"; } //$NON-NLS-1$
            String replacement = site.kind() == Kind.SYNDROMES ? syndromes(site, source, kernel.call(), prefix) : encoder(site, source, kernel.call(), prefix);
            changes.add(new Change(site.loop().getStartPosition() - owner.getStartPosition(), site.loop().getLength(), replacement));
        }
        var result = new StringBuilder(text(source, owner));
        changes.sort(Comparator.comparingInt(Change::start).reversed());
        for (var change : changes) result.replace(change.start(), change.start() + change.length(), change.source());
        result.insert(result.length() - 1, members);
        return new Emission(result.toString(), sites, List.copyOf(helpers.values()));
    }

    private static Site inspect(ForStatement loop, TypeDeclaration owner, JavaValueSourceSummary.Work work) {
        for (Kind kind : Kind.values()) {
            String template = switch (kind) { case SYNDROMES -> SYNDROMES; case SEED -> SEED; case SHIFT -> SHIFT; };
            var match = new Match(work);
            if (!loop.subtreeMatch(match, pattern(template).statements().getFirst())) continue;
            if (!(match.get("multiply") instanceof IMethodBinding) || !(match.get("output") instanceof IVariableBinding output) //$NON-NLS-1$ //$NON-NLS-2$
                    || !(match.get("coefficients") instanceof IVariableBinding coefficients) || !stable(output) || !stable(coefficients)) continue; //$NON-NLS-1$
            ASTNode current = loop;
            boolean nestedGuard = false;
            while (current != null && !(current instanceof MethodDeclaration)) {
                if (current instanceof IfStatement || current instanceof LambdaExpression) nestedGuard = true;
                current = current.getParent();
            }
            if (nestedGuard || current == null) continue;
            var method = (MethodDeclaration) current;
            if (method.isConstructor() || method.getParent() != owner) continue;
            if (kind == Kind.SYNDROMES) {
                if (loop.getParent() != method.getBody() || method.getBody().statements().size() != 1 || !primitive(method.getReturnType2().resolveBinding(), "void") //$NON-NLS-1$
                        || !array(output.getType(), "int", 1) || !array(coefficients.getType(), "int", 2) //$NON-NLS-1$ //$NON-NLS-2$
                        || !bound(match, "rows") || !bound(match, "count") || !(match.get("input") instanceof IVariableBinding input) //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
                        || !stable(input) || !array(input.getType(), "byte", 1)) continue; //$NON-NLS-1$
            } else {
                if (!array(output.getType(), "byte", 1) || !array(coefficients.getType(), "int", 1) //$NON-NLS-1$ //$NON-NLS-2$
                        || !bound(match, "upper") || !bound(match, "lower") || !bound(match, "scalar")) continue; //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
                if (kind == Kind.SHIFT && (!(match.get("previous") instanceof IVariableBinding previous) //$NON-NLS-1$
                        || previous.isField() || !primitive(previous.getType(), "byte"))) continue; //$NON-NLS-1$
            }
            boolean[] qualified = {true};
            loop.accept(new ASTVisitor() {
                @Override public boolean visit(MethodInvocation call) { qualified[0] &= JavaComputedByteField.staticReceiver(call); return true; }
            });
            if (qualified[0]) return new Site(loop, match, kind);
        }
        return null;
    }

    private static String encoder(Site s, String source, String helper, String p) {
        String output = s.name("output"), coefficient = s.name("coefficients"), scalar = s.name("scalar"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
        String n = p + "Count", index = p + "Index", packed = p + "Product"; //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
        StringBuilder text = new StringBuilder("{\nint " + n + " = " + s.name("upper") + " - " + s.name("lower") + ";\n"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$ //$NON-NLS-5$ //$NON-NLS-6$
        text.append("if (").append(n).append(" >= 8 && ").append(output).append(" != null && ").append(n).append(" <= ").append(output) //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
            .append(".length && ").append(coefficient).append(" != null && ").append(n).append(" <= ").append(coefficient).append(".length) {\nint ").append(index).append(" = 0;\n") //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$ //$NON-NLS-5$
            .append("for (; ").append(index).append(" <= ").append(n).append(" - 8; ").append(index).append(" += 8) {\n"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
        if (s.kind() == Kind.SHIFT) for (int lane = 0; lane < 8; lane++)
            text.append("byte ").append(p).append("Old").append(lane).append(" = ").append(output).append('[').append(index).append(" + ").append(lane).append("];\n"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$ //$NON-NLS-5$
        text.append("long ").append(packed).append(" = ").append(helper).append('(').append(scalar).append(", ").append(pack(coefficient, index, null)).append(");\n"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
        for (int lane = 0; lane < 8; lane++) {
            text.append(output).append('[').append(index).append(" + ").append(lane).append("] = (byte) ("); //$NON-NLS-1$ //$NON-NLS-2$
            if (s.kind() == Kind.SHIFT) text.append(lane == 0 ? s.name("previous") : p + "Old" + (lane - 1)).append(" ^ "); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
            text.append("((").append(packed).append(" >>> ").append(8 * lane).append(") & 255));\n"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
        }
        if (s.kind() == Kind.SHIFT) text.append(s.name("previous")).append(" = ").append(p).append("Old7;\n"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
        text.append("}\n").append(tail(s, source, index, n)).append("\n} else {\n").append(text(source, s.loop())).append("\n}\n}"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
        return text.toString();
    }

    private static String syndromes(Site s, String source, String helper, String p) {
        String out = s.name("output"), input = s.name("input"), matrix = s.name("coefficients"), rows = s.name("rows"), count = s.name("count"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$ //$NON-NLS-5$
        String row = p + "Row", column = p + "Column", safe = p + "Safe", value = p + "Value"; //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
        var result = new StringBuilder("{\nboolean " + safe + " = " + rows + " >= 4 && " + out + " != null && " + rows + " <= " + out + ".length / 2 && " //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$ //$NON-NLS-5$ //$NON-NLS-6$
            + input + " != null && " + count + " >= 1 && " + count + " <= " + input + ".length && " + matrix + " != null && " + rows + " <= " + matrix + ".length / 2;\n"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$ //$NON-NLS-5$ //$NON-NLS-6$ //$NON-NLS-7$
        result.append("for (int ").append(row).append(" = 0; ").append(safe).append(" && ").append(row).append(" < 2 * ").append(rows).append("; ").append(row).append("++) {\n") //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$ //$NON-NLS-5$ //$NON-NLS-6$
            .append(safe).append(" = ").append(matrix).append('[').append(row).append("] != null && ").append(matrix).append('[').append(row).append("] != ").append(out) //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
            .append(" && ").append(matrix).append('[').append(row).append("].length >= ").append(count).append(" - 1;\n}\nif (").append(safe).append(") {\nint ").append(row).append(" = 0;\n") //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$ //$NON-NLS-5$
            .append("for (; ").append(row).append(" <= 2 * ").append(rows).append(" - 8; ").append(row).append(" += 8) {\nlong ").append(value).append(" = 0x0101010101010101L * (").append(input).append("[0] & 255);\n") //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$ //$NON-NLS-5$ //$NON-NLS-6$
            .append("for (int ").append(column).append(" = 1; ").append(column).append(" < ").append(count).append("; ").append(column).append("++) {\n") //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$ //$NON-NLS-5$
            .append(value).append(" ^= ").append(helper).append('(').append(input).append('[').append(column).append("] & 255, ").append(pack(matrix, row, column + " - 1")).append(");\n}\n"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
        for (int lane = 0; lane < 8; lane++) result.append(out).append('[').append(row).append(" + ").append(lane).append("] ^= (int) ((").append(value).append(" >>> ").append(8 * lane).append(") & 255);\n"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
        result.append("}\n").append(tail(s, source, row, "2 * " + rows)).append("\n} else {\n").append(text(source, s.loop())).append("\n}\n}"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$ //$NON-NLS-5$
        return result.toString();
    }

    private static String tail(Site site, String source, String cursor, String bound) {
        // The original loop variable remains in scope inside its unchanged body, including comments.
        String name = site.name(site.kind() == Kind.SYNDROMES ? "row" : "column"); //$NON-NLS-1$ //$NON-NLS-2$
        return "for (int " + name + " = " + cursor + "; " + name + " < " + bound + "; " + name + "++) " + text(source, site.loop().getBody()); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$ //$NON-NLS-5$ //$NON-NLS-6$
    }
    private static String pack(String array, String first, String second) {
        var values = new ArrayList<String>();
        for (int lane = 0; lane < 8; lane++) values.add("((long) (" + array + "[" + first + " + " + lane + "]" + (second == null ? "" : "[" + second + "]") + " & 255) << " + (8 * lane) + ")"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$ //$NON-NLS-5$ //$NON-NLS-6$ //$NON-NLS-7$ //$NON-NLS-8$ //$NON-NLS-9$
        return String.join(" | ", values); //$NON-NLS-1$
    }
    private static String helper(String name, int modulus) {
        var result = new StringBuilder("\nprivate static long " + name + "(int scalar, long vector) {\nint s0 = scalar & 255;\n"); //$NON-NLS-1$ //$NON-NLS-2$
        for (int bit = 1; bit < 8; bit++) result.append("int s").append(bit).append(" = ((s").append(bit - 1).append(" << 1) ^ (").append(modulus).append(" & -(s").append(bit - 1).append(" >>> 7))) & 255;\n"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$ //$NON-NLS-5$
        result.append("return "); //$NON-NLS-1$
        for (int bit = 0; bit < 8; bit++) {
            if (bit != 0) result.append(" ^ "); //$NON-NLS-1$
            result.append("((vector >>> ").append(bit).append(") & 0x0101010101010101L) * s").append(bit); //$NON-NLS-1$ //$NON-NLS-2$
        }
        return result.append(";\n}\n").toString(); //$NON-NLS-1$
    }

    static boolean isRegion(MathematicalAnalysis.VerifiedRegion region) { return region.proof() != null && SCHEMA.equals(region.proof().schemaRevision()); }
    static void verifyCombined(CompilationUnit original, String source, CompilationUnit generated, String after,
            MathematicalAnalysis.VerifiedRegion region, List<MathematicalAnalysis.Replacement> edits,
            MathCleanUpOptions options, JavaValueSourceSummary.Work work) {
        int shifted = region.offset();
        for (var edit : edits) if (edit.offset() < region.offset()) shifted += edit.replacement().length() - edit.length();
        require(after.startsWith(region.replacement(), shifted));
        ASTNode node = NodeFinder.perform(original, region.offset(), region.length()); require(node instanceof TypeDeclaration);
        // Replay the complete source schedule and numeric qualification; the receipt itself grants no permission.
        require(region.sourcePlan() != null && !region.sourcePlan().nodes().isEmpty());
        region.sourcePlan().resolve(original, source);
        var replay = derive(original, source, (TypeDeclaration) node, -1, 0,
            region.sourcePlan().nodes().stream().map(JavaSourceRewritePlan.Node::offset).toList(), options, work);
        if (replay == null) throw JavaValueSourceSummary.unavailable("COMPUTED_BYTE_PACKING_REPLAY"); //$NON-NLS-1$
        require(replay.source().equals(region.replacement()));
        ASTNode output = NodeFinder.perform(generated, shifted, region.replacement().length()); require(output instanceof TypeDeclaration);
        verifyBindings((TypeDeclaration) output, work);
        verifyKernels(generated, (TypeDeclaration) output, replay.kernels(), work);
    }
    private static void verifyKernels(CompilationUnit ast, TypeDeclaration owner, List<Kernel> kernels, JavaValueSourceSummary.Work work) {
        for (Kernel kernel : kernels) {
            if (kernel.external() == null) {
                var methods = java.util.Arrays.stream(owner.getMethods()).filter(method -> method.getName().getIdentifier().equals(kernel.call())).toList();
                require(methods.size() == 1 && JavaPackedByteKernel.verify(ast, methods.getFirst(), kernel.field(), work));
            } else {
                int[] count = {0};
                owner.accept(new ASTVisitor() {
                    @Override public boolean visit(MethodInvocation call) {
                        work.charge(1);
                        if ((call.getExpression() + "." + call.getName()).equals(kernel.call())) { //$NON-NLS-1$
                            require(same(call.resolveMethodBinding(), kernel.external())); count[0]++;
                        }
                        return true;
                    }
                });
                require(count[0] > 0);
            }
        }
    }
    private static void verifyBindings(TypeDeclaration type, JavaValueSourceSummary.Work work) {
        type.accept(new ASTVisitor() {
            @Override public boolean visit(SimpleName node) { work.charge(1); require(valid(node.resolveBinding())); return true; }
        });
    }
    private static boolean array(ITypeBinding type, String element, int dimensions) { return valid(type) && type.isArray() && type.getDimensions() == dimensions && primitive(type.getElementType(), element); }
    private static boolean stable(IVariableBinding value) { return valid(value) && !value.isField() && (value.isEffectivelyFinal() || Modifier.isFinal(value.getModifiers())); }
    private static boolean bound(Match match, String key) { return match.get(key) instanceof IVariableBinding value && stable(value) && primitive(value.getType(), "int"); } //$NON-NLS-1$
    private static String unique(String proposed, java.util.Set<String> names, JavaValueSourceSummary.Work work) {
        for (;;) {
            work.charge(1L + proposed.length());
            if (names.add(proposed)) return proposed;
            proposed += "_"; //$NON-NLS-1$
        }
    }
    private static boolean hasPrefix(java.util.Set<String> names, String prefix, String self, JavaValueSourceSummary.Work work) {
        for (String name : names) {
            work.charge(1L + 2L * Math.min(name.length(), prefix.length()));
            if (!name.equals(self) && name.startsWith(prefix)) return true;
        }
        return false;
    }
    private static String text(String source, ASTNode node) { return source.substring(node.getStartPosition(), node.getStartPosition() + node.getLength()); }
    private static boolean overlap(int a, int size, int b, int other) { return a < b + other && b < a + size; }
    private static void require(boolean valid) { if (!valid) throw JavaValueSourceSummary.unavailable("COMPUTED_BYTE_PACKING_REPLAY"); } //$NON-NLS-1$
}
