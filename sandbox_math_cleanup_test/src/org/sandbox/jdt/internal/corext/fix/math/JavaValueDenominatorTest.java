/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.internal.corext.fix.math;

import static org.junit.jupiter.api.Assertions.*;
import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import javax.tools.ToolProvider;
import org.eclipse.core.runtime.NullProgressMonitor;
import org.eclipse.jdt.core.JavaCore;
import org.eclipse.jdt.core.dom.*;
import org.eclipse.jface.text.Document;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.sandbox.jdt.math.tests.StrictCompilerOptions;
import de.regelsuche.sdk.optimization.*;

class JavaValueDenominatorTest {
    @TempDir Path directory;
    private static MathCleanUpOptions options() {
        return options(true);
    }
    private static MathCleanUpOptions options(boolean enabled) {
        return new MathCleanUpOptions(true, java.util.Set.of(NumericKind.BIG_INTEGER), SafetyProfile.PRESERVE_JAVA,
            OptimizationGoal.LOWER_ESTIMATED_RUNTIME, 40_000_000, 20_000, false, 8, List.of(), enabled,
            MathCleanUpOptions.ExplanationMode.NONE, 60);
    }
    private static String valueSource(String name, int modulus) {
        return ("""
            import java.math.BigInteger;
            public final class PairResidue {
                public static final BigInteger P = BigInteger.valueOf(MODULUS);
                public static final PairResidue UNIT = create(BigInteger.ONE, BigInteger.ZERO);
                private final BigInteger alpha, beta;
                private PairResidue(BigInteger a, BigInteger b) { this.alpha = a; this.beta = b; }
                public static PairResidue create(BigInteger a, BigInteger b) { return new PairResidue(a, b); }
                public BigInteger real() { return alpha; }
                public BigInteger imaginary() { return beta; }
                public PairResidue plus(PairResidue other) {
                    return new PairResidue(alpha.add(other.alpha).mod(P), beta.add(other.beta).mod(P));
                }
                public PairResidue product(PairResidue other) {
                    BigInteger ac = alpha.multiply(other.alpha), bd = beta.multiply(other.beta);
                    BigInteger ad = alpha.multiply(other.beta), bc = beta.multiply(other.alpha);
                    return new PairResidue(ac.subtract(bd).mod(P), ad.add(bc).mod(P));
                }
                public PairResidue squared() { return product(this); }
                public boolean empty() { return alpha.signum() == 0 && beta.signum() == 0; }
                public PairResidue reciprocal() {
                    if (empty()) { throw new ArithmeticException("zero pair"); }
                    BigInteger norm = alpha.multiply(alpha).add(beta.multiply(beta)).mod(P);
                    BigInteger inverse = norm.modInverse(P);
                    return new PairResidue(alpha.multiply(inverse).mod(P), beta.negate().multiply(inverse).mod(P));
                }
            }
            """).replace("PairResidue", name).replace("MODULUS", Integer.toString(modulus));
    }
    private static String source(String name, int modulus, List<NumberPair> base) {
        var square = multiply(base, base, modulus); var cube = multiply(square, base, modulus);
        return ("""
            import java.math.BigInteger;
            public final class Transform {
                private static final PairResidue[] A = { COEFFICIENTS_A };
                private static final PairResidue[] B = { COEFFICIENTS_B };
                private static final PairResidue[] C = { COEFFICIENTS_C };
                private static final PairResidue[] D = { COEFFICIENTS_D };
                public static int calls;
                /** Evaluates both rational components.
                 * @param input polynomial argument
                 * @param weight second-component weight
                 * @return the two components
                 */
                public static PairResidue[] transform(PairResidue input, PairResidue weight) {
                    calls++;
                    PairResidue numeratorX = polynomial(A, input);
                    PairResidue denominatorX = polynomial(B, input);
                    PairResidue numeratorY = polynomial(C, input);
                    PairResidue denominatorY = polynomial(D, input);
                    PairResidue outputX = numeratorX.product(denominatorX.reciprocal());
                    PairResidue outputY = weight.product(numeratorY).product(denominatorY.reciprocal());
                    return new PairResidue[] { outputX, outputY };
                }
                private static PairResidue polynomial(PairResidue[] coefficients, PairResidue input) {
                    PairResidue sum = coefficients[coefficients.length - 1];
                    for (int i = coefficients.length - 2; i >= 0; --i) { sum = sum.product(input).plus(coefficients[i]); }
                    return sum;
                }
                public static String execute(String a, String b) {
                    calls = 0;
                    PairResidue input = "null-object".equals(a) ? null : PairResidue.create(number(a), number(b));
                    try {
                        PairResidue[] result = transform(input, PairResidue.create(BigInteger.valueOf(2), BigInteger.valueOf(3)));
                        return result[0].real()+","+result[0].imaginary()+";"+result[1].real()+","+result[1].imaginary()+":"+calls;
                    } catch (RuntimeException failure) { return failure.getClass().getName()+":"+failure.getMessage()+":"+calls; }
                }
                private static BigInteger number(String value) { return "null".equals(value) ? null : "subclass".equals(value) ? new NoisyInteger() : new BigInteger(value); }
                private static final class NoisyInteger extends BigInteger {
                    private static final long serialVersionUID = 1L;
                    NoisyInteger() { super("2"); }
                    @Override public int signum() { calls += 100; return super.signum(); }
                }
            }
            """).replace("COEFFICIENTS_A", constants(List.of(new NumberPair(2, 1), new NumberPair(1, 0))))
            .replace("COEFFICIENTS_B", constants(square)).replace("COEFFICIENTS_C", constants(List.of(new NumberPair(3, 2), new NumberPair(4, 1))))
            .replace("COEFFICIENTS_D", constants(cube)).replace("PairResidue", name);
    }
    private record NumberPair(BigInteger real, BigInteger imaginary) {
        NumberPair(long real, long imaginary) { this(BigInteger.valueOf(real), BigInteger.valueOf(imaginary)); }
    }
    private static List<NumberPair> multiply(List<NumberPair> left, List<NumberPair> right, int modulus) {
        var p = BigInteger.valueOf(modulus); var values = new ArrayList<NumberPair>();
        for (int i = 0; i < left.size() + right.size() - 1; i++) values.add(new NumberPair(0, 0));
        for (int i = 0; i < left.size(); i++) for (int j = 0; j < right.size(); j++) {
            var a = left.get(i); var b = right.get(j); var old = values.get(i + j);
            values.set(i + j, new NumberPair(old.real().add(a.real().multiply(b.real())).subtract(a.imaginary().multiply(b.imaginary())).mod(p),
                old.imaginary().add(a.real().multiply(b.imaginary())).add(a.imaginary().multiply(b.real())).mod(p)));
        }
        return values;
    }
    private static String constants(List<NumberPair> values) {
        return values.stream().map(value -> "PairResidue.create(new BigInteger(\"" + value.real() + "\"), new BigInteger(\"" + value.imaginary() + "\"))")
            .collect(java.util.stream.Collectors.joining(", "));
    }
    private MathematicalAnalysis.SourceEnvironment environment() {
        return new MathematicalAnalysis.SourceEnvironment(directory.resolve("Transform.java").toString(), List.of(), List.of(directory.toString()), List.of("UTF-8"), StrictCompilerOptions.allWarnings(8));
    }
    private CompilationUnit parse(String source) throws Exception {
        Files.writeString(directory.resolve("Transform.java"), source);
        var parser = ASTParser.newParser(AST.getJLSLatest()); parser.setSource(source.toCharArray());
        parser.setUnitName(environment().unitName()); parser.setEnvironment(new String[0], new String[] {directory.toString()}, new String[] {"UTF-8"}, true);
        var compiler = StrictCompilerOptions.allWarnings(8); JavaCore.setComplianceOptions("1.8", compiler);
        parser.setCompilerOptions(compiler); parser.setResolveBindings(true);
        var ast = (CompilationUnit) parser.createAST(null);
        assertTrue(Arrays.stream(ast.getProblems()).noneMatch(problem -> problem.isError()), () -> Arrays.toString(ast.getProblems())); return ast;
    }
    private MathematicalAnalysis.Analysis analyze(String source) throws Exception {
        return MathematicalAnalysis.analyze(parse(source), source, options(), new NullProgressMonitor(), -1, 0, environment());
    }
    private String apply(String source, MathematicalAnalysis.Analysis analysis) throws Exception {
        var document = new Document(source); var undo = analysis.newEdit().apply(document); String generated = document.get();
        undo.apply(document); assertEquals(source, document.get()); return generated;
    }

    @Test void ordinaryAnalysisCompilesExecutesAndUndoesIndependentQuadraticValues() throws Exception {
        for (int modulus : new int[] {43, 59, 45}) {
            String name = "PairResidue";
            var base = modulus == 59 ? List.of(new NumberPair(2, 3), new NumberPair(4, 1), new NumberPair(1, 0))
                : List.of(new NumberPair(3, 2), new NumberPair(1, 0));
            String field = valueSource(name, modulus), source = source(name, modulus, base);
            Files.writeString(directory.resolve(name + ".java"), field);
            var analysis = analyze(source);
            assertTrue(analysis.evidence().stream().anyMatch(JavaValueDenominatorOptimizer::isRegion), () -> analysis.diagnostics().toString());
            String generated = apply(source, analysis);
            assertTrue(generated.contains(".gcd(")); assertTrue(generated.contains(JavaComputationExtractor.ORIGINAL_FALLBACK_MARKER));
            assertFalse(analysis.documentation().isEmpty());
            var actual = execute(generated, name, field);
            assertEquals(execute(source, name, field), actual);
            for (int i = 0; i < samples().size(); i++) {
                var sample = samples().get(i);
                if (sample.real().startsWith("null") || sample.real().equals("subclass") || sample.imaginary().equals("null")) continue;
                try { assertEquals(oracle(sample, modulus, base), actual.get(i), sample.toString()); }
                catch (ArithmeticException nonunit) { assertTrue(actual.get(i).startsWith("java.lang.ArithmeticException:")); }
            }
            if (modulus != 59) assertTrue(actual.stream().anyMatch(value -> value.equals("java.lang.ArithmeticException:zero pair:1")));
            if (modulus == 45) assertTrue(actual.stream().anyMatch(value -> value.equals("java.lang.ArithmeticException:BigInteger not invertible.:1")));
        }
    }

    @Test void ordinaryAnalysisUsesSourceProvedRenamedBarrettKernelsAcrossPrimeAndCompositeModuli() throws Exception {
        for (int modulus : new int[] {43, 45, 59}) {
            String name = "CoupledResidues";
            var base = modulus == 59 ? List.of(new NumberPair(2, 3), new NumberPair(4, 1), new NumberPair(1, 0))
                : List.of(new NumberPair(3, 2), new NumberPair(1, 0));
            String field = barrettSource(name, modulus).replace("reduce", "canonicalize").replace("product", "compose");
            String source = source(name, modulus, base).replace("product", "compose");
            Path dependency = directory.resolve(name + ".java"); Files.writeString(dependency, field);
            var analysis = analyze(source);
            assertTrue(analysis.evidence().stream().anyMatch(JavaValueDenominatorOptimizer::isRegion), () -> analysis.diagnostics().toString());
            String generated = apply(source, analysis);
            assertTrue(generated.contains(name + ".RECIPROCAL"), "Actual runtime metadata must be guarded");
            var actual = execute(generated, name, field); assertEquals(execute(source, name, field), actual);
            for (int i = 0; i < samples().size(); i++) {
                var sample = samples().get(i);
                if (sample.real().startsWith("null") || sample.real().equals("subclass") || sample.imaginary().equals("null")) continue;
                try { assertEquals(oracle(sample, modulus, base), actual.get(i), sample.toString()); }
                catch (ArithmeticException nonunit) { assertTrue(actual.get(i).startsWith("java.lang.ArithmeticException:")); }
            }
            Files.writeString(dependency, field.replace("r.compareTo(P) >= 0", "r.compareTo(P) > 0"));
            assertThrows(IllegalArgumentException.class, analysis::newEdit, "The actual kernel source belongs to Apply freshness");
        }
    }

    @Test void normalAnalysisRejectsOpenBarrettRangesAndAlteredMetadataOrCorrectionBodies() throws Exception {
        String field = barrettSource("PairResidue", 43);
        String source = source("PairResidue", 43, List.of(new NumberPair(3, 2), new NumberPair(1, 0)));
        for (String invalid : List.of(field.replace("shiftLeft(12)", "shiftLeft(11)"), field.replace("K = 6", "K = 5"),
                field.replace("r.compareTo(P) >= 0", "r.compareTo(P) > 0"),
                field.replace("r = r.subtract(P)", "r = r.add(P)"),
                field.replace("reduce(ac.add(P.multiply(P)).subtract(bd))", "reduce(ac.subtract(bd))"),
                field.replace("a = alpha.mod(P)", "a = alpha"))) {
            Files.writeString(directory.resolve("PairResidue.java"), invalid);
            assertFalse(analyze(source).evidence().stream().anyMatch(JavaValueDenominatorOptimizer::isRegion));
        }
    }

    private static String barrettSource(String name, int modulus) {
        return valueSource(name, modulus)
            .replace("public static final " + name + " UNIT", "public static final BigInteger RECIPROCAL = BigInteger.ONE.shiftLeft(12).divide(P);\n"
                + "private static final int K = 6;\npublic static final " + name + " UNIT")
            .replace("alpha.add(other.alpha).mod(P)", "reduce(alpha.mod(P).add(other.alpha.mod(P)))")
            .replace("beta.add(other.beta).mod(P)", "reduce(beta.mod(P).add(other.beta.mod(P)))")
            .replace("BigInteger ac = alpha.multiply(other.alpha), bd = beta.multiply(other.beta);",
                "BigInteger a = alpha.mod(P), b = beta.mod(P), c = other.alpha.mod(P), d = other.beta.mod(P);\n"
                    + "BigInteger ac = a.multiply(c), bd = b.multiply(d);")
            .replace("BigInteger ad = alpha.multiply(other.beta), bc = beta.multiply(other.alpha);", "BigInteger ad = a.multiply(d), bc = b.multiply(c);")
            .replace("ac.subtract(bd).mod(P)", "reduce(ac.add(P.multiply(P)).subtract(bd))").replace("ad.add(bc).mod(P)", "reduce(ad.add(bc))")
            .replace("BigInteger norm = alpha.multiply(alpha).add(beta.multiply(beta)).mod(P);",
                "BigInteger a = alpha.mod(P), b = beta.mod(P);\nBigInteger norm = reduce(a.multiply(a).add(b.multiply(b)));")
            .replace("alpha.multiply(inverse).mod(P)", "reduce(a.multiply(inverse))")
            .replace("beta.negate().multiply(inverse).mod(P)", "reduce(P.subtract(b).multiply(inverse))")
            .replace("public " + name + " squared()", "private static BigInteger reduce(BigInteger x) {\n"
                + "BigInteger q = x.multiply(RECIPROCAL).shiftRight(2 * K);\nBigInteger r = x.subtract(q.multiply(P));\n"
                + "if (r.compareTo(P) >= 0) r = r.subtract(P);\nif (r.compareTo(P) >= 0) { r = r.subtract(P); }\nreturn r;\n}\n"
                + "public " + name + " squared()");
    }

    @Test void renamingPreservesAdmissionAndChangedSourceArithmeticOrEscapesReject() throws Exception {
        var base = List.of(new NumberPair(6, 4), new NumberPair(1, 0));
        String field = valueSource("ResiduePair", 43).replace("product", "compose").replace("plus", "join").replace("reciprocal", "undo").replace("squared", "repeat");
        String source = source("ResiduePair", 43, base).replace("product", "compose").replace("plus", "join").replace("reciprocal", "undo")
            .replace("polynomial", "evaluate").replace("input", "mathCommonDenominator");
        Files.writeString(directory.resolve("ResiduePair.java"), field);
        var analysis = analyze(source); assertTrue(analysis.evidence().stream().anyMatch(JavaValueDenominatorOptimizer::isRegion), () -> analysis.diagnostics().toString());
        String generated = apply(source, analysis); assertTrue(generated.contains("mathCommonDenominator_"));
        assertEquals(execute(source, "ResiduePair", field), execute(generated, "ResiduePair", field));
        for (String invalid : List.of(field.replace("ac.subtract(bd)", "ac.add(bd)"),
                field.replace("alpha.signum() == 0", "alpha.signum() == 1"),
                field.replace("return alpha;", "System.out.print(alpha); return alpha;"),
                field.replace("public BigInteger real()", "public synchronized BigInteger real()"),
                field.replace("alpha.multiply(alpha).add(beta.multiply(beta))", "alpha.add(beta)"),
                field.replace("BigInteger.valueOf(43)", "BigInteger.valueOf(47)"))) {
            Files.writeString(directory.resolve("ResiduePair.java"), invalid);
            assertFalse(analyze(source).evidence().stream().anyMatch(JavaValueDenominatorOptimizer::isRegion));
        }
        Files.writeString(directory.resolve("ResiduePair.java"), field);
        assertFalse(analyze(source.replace("public static int calls;", "public static int calls; public static ResiduePair[] leak() { return B; }")).evidence()
            .stream().anyMatch(JavaValueDenominatorOptimizer::isRegion));
        assertFalse(analyze(source.replace("calls++;", "calls++; (B[0]) = A[0];")).evidence()
            .stream().anyMatch(JavaValueDenominatorOptimizer::isRegion));
        assertFalse(analyze(source.replace("{ outputX, outputY }", "{ outputX, outputY, denominatorX }")).evidence()
            .stream().anyMatch(JavaValueDenominatorOptimizer::isRegion));
    }

    @Test void cyclicInitializationCannotTurnCapturedNullComponentsIntoConstants() throws Exception {
        var base = List.of(new NumberPair(3, 2), new NumberPair(1, 0));
        String field = valueSource("PairResidue", 43).replace("public static final BigInteger P", "private static final int CAPTURE = Transform.capture();\n"
            + "public static final BigInteger SAVED = BigInteger.valueOf(5);\npublic static final BigInteger P");
        String source = source("PairResidue", 43, base).replace("new BigInteger(\"5\")", "PairResidue.SAVED")
            .replace("public static int calls;", "public static int calls; public static int capture() { return 1; }");
        Files.writeString(directory.resolve("PairResidue.java"), field);
        var analysis = analyze(source); assertTrue(analysis.evidence().stream().anyMatch(JavaValueDenominatorOptimizer::isRegion), () -> analysis.diagnostics().toString());
        var before = execute(source, "PairResidue", field); var after = execute(apply(source, analysis), "PairResidue", field);
        assertEquals(before, after);
        assertTrue(after.stream().allMatch(value -> value.startsWith("java.lang.NullPointerException:")));
    }

    @Test void replayChecksChangedCoefficientsGuardsScheduleOutputsAndRetainedFallback() throws Exception {
        String source = source("PairResidue", 43, List.of(new NumberPair(3, 2), new NumberPair(1, 0)));
        Files.writeString(directory.resolve("PairResidue.java"), valueSource("PairResidue", 43));
        var analysis = analyze(source); var region = analysis.evidence().stream().filter(JavaValueDenominatorOptimizer::isRegion).findFirst().orElseThrow();
        String replacement = region.replacement();
        var mutations = List.of(
            once(replacement, "mathCommonDenominator = PairResidue.create(new java.math.BigInteger(\"1\")", "mathCommonDenominator = PairResidue.create(new java.math.BigInteger(\"2\")"),
            once(replacement, ".gcd(new java.math.BigInteger(\"43\"))", ".gcd(new java.math.BigInteger(\"1\"))"),
            once(replacement, ".length == 3", ".length >= 1"),
            once(replacement, "mathCommonDenominator.reciprocal()", "input.reciprocal()"),
            once(replacement, "mathInverseSquare.product(mathCommonInverse)", "mathCommonInverse.product(mathCommonInverse)"),
            once(replacement, "numeratorX.product(mathInverseSquare)", "numeratorX.product(mathInverseCube)"),
            once(replacement, "polynomial(A, input)", "polynomial(C, input)"),
            once(replacement, "{ outputX, outputY }", "{ outputY, outputX }"),
            replacement.substring(0, replacement.lastIndexOf("{ outputX, outputY }"))
                + replacement.substring(replacement.lastIndexOf("{ outputX, outputY }")).replace("{ outputX, outputY }", "{ outputY, outputX }"));
        for (String mutation : mutations) {
            String changed = source.substring(0, region.offset()) + mutation + source.substring(region.offset() + region.length());
            var parsed = parse(changed);
            // Rebind the entire edit envelope: the independent source/schedule replay must reject it.
            var plan = new JavaSourceRewritePlan("Transform.java", JavaComputationTask.hash(source), source.length(), region.offset(), region.length(),
                List.of(), List.of(), Map.of(), List.of(new JavaSourceRewritePlan.Change(region.offset(), region.length(), JavaComputationTask.hash(region.original()), mutation)));
            var altered = new MathematicalAnalysis.VerifiedRegion(region.offset(), region.length(), region.proof(), region.cost(), region.original(), mutation, null, plan);
            assertThrows(IllegalArgumentException.class, () -> JavaValueDenominatorOptimizer.verifyCombined(parsed, changed, altered, List.of(),
                options(), environment(), new NullProgressMonitor(), new JavaValueSourceSummary.Work(options().workBudget(), options(), () -> false)));
        }
    }

    @Test void requestConsentSelectionCancellationAndDependencyFreshnessRemainRequired() throws Exception {
        String source = source("PairResidue", 43, List.of(new NumberPair(3, 2), new NumberPair(1, 0)));
        Path dependency = directory.resolve("PairResidue.java"); String field = valueSource("PairResidue", 43); Files.writeString(dependency, field);
        var ast = parse(source); var settings = options();
        assertFalse(MathematicalAnalysis.analyze(ast, source, options(false), null, -1, 0, environment()).evidence().stream().anyMatch(JavaValueDenominatorOptimizer::isRegion));
        var method = Arrays.stream(((TypeDeclaration) ast.types().getFirst()).getMethods()).filter(value -> value.getName().getIdentifier().equals("transform")).findFirst().orElseThrow();
        int start = method.getBody().getStartPosition(), length = method.getBody().getLength();
        for (int[] selection : new int[][] {{start - 1, 1}, {start + length, 0}, {start, 0}, {start + length - 1, 1}}) {
            var result = MathematicalAnalysis.analyze(parse(source), source, settings, null, selection[0], selection[1], environment());
            assertEquals(selection[0] >= start && selection[0] < start + length, result.evidence().stream().anyMatch(JavaValueDenominatorOptimizer::isRegion));
        }
        for (var work : List.of(new JavaValueSourceSummary.Work(0, settings, () -> false),
                new JavaValueSourceSummary.Work(settings.workBudget(), settings, () -> true))) {
            var edits = new ArrayList<MathematicalAnalysis.Replacement>(); var evidence = new ArrayList<MathematicalAnalysis.VerifiedRegion>();
            try (var _ = JavaSourceContext.open(ast, source, environment(), null, settings)) {
                assertThrows(IllegalArgumentException.class, () -> JavaValueDenominatorOptimizer.optimize(ast, source, settings, null, -1, 0,
                    Map.of(), environment(), edits, evidence, new ArrayList<>(), work, new MathematicalJavadoc()));
            }
            assertTrue(edits.isEmpty()); assertTrue(evidence.isEmpty());
        }
        var analysis = analyze(source); assertTrue(analysis.evidence().stream().anyMatch(JavaValueDenominatorOptimizer::isRegion));
        Files.writeString(dependency, field.replace("ac.subtract(bd)", "ac.add(bd)"));
        assertThrows(IllegalArgumentException.class, analysis::newEdit);
    }

    @Test void aPackageLookingValueCannotRebindTheEmittedJdkGuard() throws Exception {
        String source = source("PairResidue", 43, List.of(new NumberPair(3, 2), new NumberPair(1, 0)))
            .replace("public static int calls;", """
                public static int calls;
                private static final PretendJava java = new PretendJava();
                private static final class PretendJava { private final PretendUtil util = new PretendUtil(); }
                private static final class PretendUtil { private final PretendObjects Objects = new PretendObjects(); }
                private static final class PretendObjects { public boolean nonNull(Object ignored) { calls++; return true; } }
                """);
        Files.writeString(directory.resolve("PairResidue.java"), valueSource("PairResidue", 43));
        assertFalse(analyze(source).evidence().stream().anyMatch(JavaValueDenominatorOptimizer::isRegion));
    }

    @Test void undocumentedMethodRetainsStrictDiagnosticsAndUsesOrdinaryMetadata() throws Exception {
        String documented = source("PairResidue", 43, List.of(new NumberPair(3, 2), new NumberPair(1, 0)));
        int start = documented.indexOf("/** Evaluates"), end = documented.indexOf("*/", start) + 2;
        String source = documented.substring(0, start) + documented.substring(end);
        Files.writeString(directory.resolve("PairResidue.java"), valueSource("PairResidue", 43));
        var analysis = analyze(source); assertTrue(analysis.evidence().stream().anyMatch(JavaValueDenominatorOptimizer::isRegion), () -> analysis.diagnostics().toString());
        String generated = apply(source, analysis);
        assertTrue(generated.contains(" * Mathematics cleanup:")); assertFalse(generated.contains("/**"));
        assertFalse(generated.contains("@param")); assertFalse(generated.contains("@return"));
        assertEquals(execute(source, "PairResidue", valueSource("PairResidue", 43)), execute(generated, "PairResidue", valueSource("PairResidue", 43)));
    }

    private static String once(String value, String before, String after) {
        int index = value.indexOf(before); assertTrue(index >= 0, before);
        return value.substring(0, index) + after + value.substring(index + before.length());
    }
    private record Sample(String real, String imaginary) { }
    private static List<Sample> samples() {
        var samples = new ArrayList<Sample>();
        for (String a : List.of("0", "1", "3", "17", "40", "41", "42", "-1", "100", "null", "null-object", "subclass"))
            for (String b : List.of("0", "2", "41", "43", "null")) samples.add(new Sample(a, b));
        return samples;
    }
    // Independent direct polynomial evaluation and exhaustive inverse lookup, without the SDK or a norm-inverse formula.
    private static String oracle(Sample sample, int modulus, List<NumberPair> base) {
        var x = new NumberPair(new BigInteger(sample.real()), new BigInteger(sample.imaginary()));
        var nx = evaluate(List.of(new NumberPair(2, 1), new NumberPair(1, 0)), x, modulus);
        var ny = evaluate(List.of(new NumberPair(3, 2), new NumberPair(4, 1)), x, modulus);
        var dx = evaluate(multiply(base, base, modulus), x, modulus);
        var dy = evaluate(multiply(multiply(base, base, modulus), base, modulus), x, modulus);
        var outX = product(nx, inverse(dx, modulus), modulus);
        var outY = product(product(new NumberPair(2, 3), ny, modulus), inverse(dy, modulus), modulus);
        return outX.real() + "," + outX.imaginary() + ";" + outY.real() + "," + outY.imaginary() + ":1";
    }
    private static NumberPair evaluate(List<NumberPair> coefficients, NumberPair input, int modulus) {
        var sum = new NumberPair(0, 0); var power = new NumberPair(1, 0); var p = BigInteger.valueOf(modulus);
        for (var coefficient : coefficients) {
            var term = product(coefficient, power, modulus);
            sum = new NumberPair(sum.real().add(term.real()).mod(p), sum.imaginary().add(term.imaginary()).mod(p));
            power = product(power, input, modulus);
        }
        return sum;
    }
    private static NumberPair product(NumberPair left, NumberPair right, int modulus) {
        var p = BigInteger.valueOf(modulus);
        return new NumberPair(left.real().multiply(right.real()).subtract(left.imaginary().multiply(right.imaginary())).mod(p),
            left.real().multiply(right.imaginary()).add(left.imaginary().multiply(right.real())).mod(p));
    }
    private static NumberPair inverse(NumberPair value, int modulus) {
        for (int a = 0; a < modulus; a++) for (int b = 0; b < modulus; b++) {
            var candidate = new NumberPair(a, b);
            if (product(value, candidate, modulus).equals(new NumberPair(1, 0))) return candidate;
        }
        throw new ArithmeticException("nonunit");
    }

    private List<String> execute(String source, String valueName, String valueSource) throws Exception {
        Path output = Files.createTempDirectory(directory, "run-"); Files.writeString(output.resolve("Transform.java"), source);
        Files.writeString(output.resolve(valueName + ".java"), valueSource);
        Files.writeString(output.resolve("Probe.java"), """
            public final class Probe {
                public static void main(String[] args) throws Exception {
                    Class.forName(args[0]);
                    for (int i = 1; i < args.length; i += 2) System.out.println(Transform.execute(args[i], args[i + 1]));
                }
            }
            """);
        assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null, "--release", "8", "-Xlint:all,-options", "-Werror", "-d", output.toString(),
            output.resolve("Transform.java").toString(), output.resolve(valueName + ".java").toString(), output.resolve("Probe.java").toString()));
        // Isolated interpreted cohorts retain helpful NPE messages. HotSpot's warmed
        // fast-throw cache can otherwise omit messages after unrelated earlier tests.
        var command = new ArrayList<>(List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
            "-Xint", "-cp", output.toString(), "Probe", valueName));
        for (var sample : samples()) { command.add(sample.real()); command.add(sample.imaginary()); }
        Path stdout = output.resolve("stdout.txt"), stderr = output.resolve("stderr.txt");
        var process = new ProcessBuilder(command).redirectOutput(stdout.toFile()).redirectError(stderr.toFile()).start();
        try {
            assertTrue(process.waitFor(30, java.util.concurrent.TimeUnit.SECONDS), "fixture process exceeded its bound");
            assertEquals(0, process.exitValue(), () -> read(stderr));
            return Files.readAllLines(stdout);
        } finally { if (process.isAlive()) process.destroyForcibly(); }
    }
    private static String read(Path file) { try { return Files.readString(file); } catch (java.io.IOException failure) { throw new java.io.UncheckedIOException(failure); } }
}
