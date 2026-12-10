/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.internal.corext.fix.math;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.InvocationTargetException;
import java.math.BigInteger;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.tools.ToolProvider;

import org.eclipse.jdt.core.compiler.IProblem;
import org.eclipse.jdt.core.dom.AST;
import org.eclipse.jdt.core.dom.ASTParser;
import org.eclipse.jdt.core.dom.CompilationUnit;
import org.eclipse.jface.text.Document;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.sandbox.jdt.math.tests.StrictCompilerOptions;

import de.regelsuche.sdk.optimization.NumericKind;
import de.regelsuche.sdk.optimization.OptimizationGoal;
import de.regelsuche.sdk.optimization.SafetyProfile;

class JavaRationalDenominatorTest {
    @TempDir Path temporary;

    private static final String SOURCE = """
        import java.math.BigInteger;
        class RationalMap {
            private static final BigInteger[] X = { BigInteger.valueOf(45), BigInteger.valueOf(33) };
            private static final BigInteger[] Y = { BigInteger.valueOf(86), BigInteger.valueOf(34), BigInteger.valueOf(100) };
            private static final BigInteger[] N = { BigInteger.ONE, BigInteger.TWO };
            private final BigInteger modulus;
            RationalMap(BigInteger modulus) { this.modulus = modulus; }
            BigInteger[] map(BigInteger value, BigInteger weight) {
                BigInteger nx = horner(N, N.length - 1, value);
                BigInteger dx = horner(X, X.length - 1, value).add(power(value, X.length)).mod(this.modulus);
                BigInteger ny = horner(N, N.length - 1, value);
                BigInteger dy = horner(Y, Y.length - 1, value).add(power(value, Y.length)).mod(this.modulus);
                BigInteger rx = nx.multiply(dx.modInverse(this.modulus)).mod(this.modulus);
                BigInteger ry = weight.multiply(ny).mod(this.modulus).multiply(dy.modInverse(this.modulus)).mod(this.modulus);
                return new BigInteger[] { rx, ry };
            }
            private BigInteger horner(BigInteger[] coefficients, int top, BigInteger value) {
                BigInteger total = coefficients[top];
                for (int i = top - 1; i >= 0; --i) {
                    total = total.multiply(value).add(coefficients[i]).mod(this.modulus);
                }
                return total;
            }
            private BigInteger power(BigInteger base, int exponent) {
                return base.modPow(BigInteger.valueOf(exponent), this.modulus);
            }
        }
        """;

    @Test void discoversTheDenominatorAndKeepsTheOriginalForOtherModuli() throws Exception {
        String generated = apply(SOURCE, true);
        assertTrue(generated.contains("mathDenominatorInverse"), generated);
        assertTrue(generated.contains("dx.modInverse(this.modulus)"), generated);
        assertTrue(generated.contains("dy.modInverse(this.modulus)"), generated);
        var compiler = StrictCompilerOptions.allWarnings(17);
        for (String source : List.of(SOURCE, generated)) {
            var problems = parse(source, compiler).getProblems();
            assertEquals(1, problems.length, Arrays.toString(problems));
            assertEquals(IProblem.MissingNonNullByDefaultAnnotationOnType, problems[0].getID());
            assertTrue(problems[0].isWarning());
        }
        assertEquals(execute(SOURCE, "map"), execute(generated, "map"));
        assertEquals(generated, apply(generated, true));
    }

    @Test void discoversTheDenominatorWithImplicitThisInHelpers() throws Exception {
        String original = SOURCE.replace("add(coefficients[i]).mod(this.modulus)", "add(coefficients[i]).mod(modulus)")
            .replace("modPow(BigInteger.valueOf(exponent), this.modulus)", "modPow(BigInteger.valueOf(exponent), modulus)");
        String generated = apply(original, true);
        assertTrue(generated.contains("mathDenominatorInverse"), generated);
        assertEquals(execute(original, "map"), execute(generated, "map"));
    }

    @Test void discoversAGenericMonicDegreeFiveBaseAndExecutesBothGuardBranches() throws Exception {
        // H = x^5 + 70*x^4 + 4*x^3 + 39*x^2 + 76*x + 30 (mod 101).
        // H = (x - 34)*(x^4 + 3*x^3 + 5*x^2 + 7*x + 11), so 34 and -67
        // exercise the common non-invertibility domain as well as ordinary inputs.
        String original = SOURCE
            .replace("{ BigInteger.valueOf(45), BigInteger.valueOf(33) }", """
                { BigInteger.valueOf(92), BigInteger.valueOf(15), BigInteger.valueOf(36),
                  BigInteger.valueOf(7), BigInteger.valueOf(67), BigInteger.valueOf(3),
                  BigInteger.valueOf(73), BigInteger.valueOf(32), BigInteger.valueOf(60), BigInteger.valueOf(39) }""")
            .replace("{ BigInteger.valueOf(86), BigInteger.valueOf(34), BigInteger.valueOf(100) }", """
                { BigInteger.valueOf(33), BigInteger.valueOf(69), BigInteger.valueOf(51),
                  BigInteger.valueOf(61), BigInteger.valueOf(43), BigInteger.valueOf(75),
                  BigInteger.valueOf(19), BigInteger.valueOf(46), BigInteger.valueOf(72),
                  BigInteger.valueOf(73), BigInteger.valueOf(71), BigInteger.valueOf(9),
                  BigInteger.valueOf(84), BigInteger.valueOf(67), BigInteger.valueOf(8) }""");
        String generated = apply(original, true);
        assertTrue(generated.contains("mathDenominatorInverse"), generated);
        assertTrue(generated.contains("this.modulus.equals(mathDenominatorModulus)"), generated);
        assertTrue(generated.contains("dx.modInverse(this.modulus)"), generated);
        assertTrue(generated.contains("dy.modInverse(this.modulus)"), generated);
        var outcomes = execute(original, "map");
        // Direct evaluation: H(0)=30, H(1)=18, N(0)=1 and N(1)=3 modulo 101.
        assertEquals("[56, 98]", outcomes.get(0));
        assertEquals("[29, 93]", outcomes.get(1));
        assertTrue(outcomes.get(2).startsWith(ArithmeticException.class.getName()));
        assertEquals(outcomes.get(2), outcomes.get(3));
        // Includes 101, 103 and 100, invalid moduli, oversized/negative inputs,
        // a BigInteger subclass and null; the latter cases keep original behavior.
        assertEquals(outcomes, execute(generated, "map"));
        assertEquals(generated, apply(generated, true));
    }

    @Test void independentReplayRejectsChangedNumeratorsOutputsReturnAndFallback() throws Exception {
        var compiler = StrictCompilerOptions.allWarnings(17);
        var options = options(true);
        var environment = new MathematicalAnalysis.SourceEnvironment("RationalMap.java", List.of(), List.of(), List.of(), compiler);
        var analysis = MathematicalAnalysis.analyze(parse(SOURCE, compiler), SOURCE, options, null, -1, 0, environment);
        var region = analysis.evidence().stream().filter(JavaRationalDenominatorOptimizer::isRegion).findFirst().orElseThrow();
        String replacement = region.replacement();
        var mutations = List.of(
            replaceOnce(replacement, "BigInteger ny = horner(N, N.length - 1, value);",
                "BigInteger ny = horner(X, X.length - 1, value);"),
            replaceOnce(replacement, "nx.multiply(mathDenominatorInverseSquared)", "nx.multiply(mathDenominatorInverseCubed)"),
            replaceOnce(replacement, "nx.multiply(mathDenominatorInverseSquared)", "ny.multiply(mathDenominatorInverseSquared)"),
            replaceOnce(replacement, ".multiply(mathDenominatorInverseCubed)", ".multiply(mathDenominatorInverseSquared)"),
            replaceOnce(replacement, "weight.multiply(ny)", "value.multiply(ny)"),
            replaceOnce(replacement, "return new BigInteger[] { rx, ry };", "return new BigInteger[] { ry, rx };"),
            replaceOnce(replacement, "return new BigInteger[] { rx, ry };", "return null;"),
            replaceOnce(replacement, "BigInteger nx = horner(N, N.length - 1, value);",
                "BigInteger nx = horner(X, X.length - 1, value);"),
            replacement.substring(0, replacement.lastIndexOf("return new BigInteger[] { rx, ry };"))
                + replacement.substring(replacement.lastIndexOf("return new BigInteger[] { rx, ry };"))
                    .replace("return new BigInteger[] { rx, ry };", "return new BigInteger[] { ry, rx };"));
        for (String mutation : mutations) {
            String changed = SOURCE.substring(0, region.offset()) + mutation + SOURCE.substring(region.offset() + region.length());
            var parsed = parse(changed, compiler);
            assertFalse(Arrays.stream(parsed.getProblems()).anyMatch(IProblem::isError), () -> Arrays.toString(parsed.getProblems()));
            // Rebind the complete source edit so rejection must come from semantic
            // replay, not an out-of-date replacement string or edit-envelope hash.
            var plan = new JavaSourceRewritePlan("RationalMap.java", JavaComputationTask.hash(SOURCE), SOURCE.length(),
                region.offset(), region.length(), List.of(), List.of(), Map.of(),
                List.of(new JavaSourceRewritePlan.Change(region.offset(), region.length(), JavaComputationTask.hash(region.original()), mutation)));
            var altered = new MathematicalAnalysis.VerifiedRegion(region.offset(), region.length(), region.proof(), region.cost(),
                region.original(), mutation, null, plan);
            assertThrows(IllegalArgumentException.class, () -> JavaRationalDenominatorOptimizer.verifyCombined(parsed, changed,
                altered, List.of(), options, new JavaValueSourceSummary.Work(options.workBudget(), options, () -> false)), mutation);
        }
        String generated = SOURCE.substring(0, region.offset()) + replacement + SOURCE.substring(region.offset() + region.length());
        for (String extraMethod : List.of(
                "private void corrupt() { mathDenominatorCoefficients[0] = BigInteger.ZERO; }",
                "private BigInteger[] escape() { return mathDenominatorCoefficients; }")) {
            String changed = generated.replace("private BigInteger power", extraMethod + "\nprivate BigInteger power");
            var parsed = parse(changed, compiler);
            assertFalse(Arrays.stream(parsed.getProblems()).anyMatch(IProblem::isError));
            assertThrows(IllegalArgumentException.class, () -> JavaRationalDenominatorOptimizer.verifyCombined(parsed, changed,
                region, List.of(), options, new JavaValueSourceSummary.Work(options.workBudget(), options, () -> false)), extraMethod);
        }
    }

    @Test void discoveryAndReplayShareTheSameWorkLimitAndCancellation() {
        var compiler = StrictCompilerOptions.allWarnings(17);
        var options = options(true);
        var environment = new MathematicalAnalysis.SourceEnvironment("RationalMap.java", List.of(), List.of(), List.of(), compiler);
        var ast = parse(SOURCE, compiler);
        var edits = new ArrayList<MathematicalAnalysis.Replacement>();
        var evidence = new ArrayList<MathematicalAnalysis.VerifiedRegion>();
        var diagnostics = new ArrayList<MathematicalAnalysis.Diagnostic>();
        var complete = new JavaValueSourceSummary.Work(options.workBudget(), options, () -> false);
        try (var _ = JavaSourceContext.open(ast, SOURCE, environment, null, options)) {
            JavaRationalDenominatorOptimizer.optimize(ast, SOURCE, options, null, -1, 0, compiler, environment,
                edits, evidence, diagnostics, complete);
            assertEquals(1, edits.size());
            long replayWork = evidence.getFirst().proof().verificationWork();
            assertTrue(replayWork > 10);
            long insufficientForReplay = complete.used - replayWork / 2;
            for (var work : List.of(new JavaValueSourceSummary.Work(0, options, () -> false),
                    new JavaValueSourceSummary.Work(insufficientForReplay, options, () -> false),
                    new JavaValueSourceSummary.Work(options.workBudget(), options, () -> true))) {
                edits.clear();
                evidence.clear();
                diagnostics.clear();
                JavaRationalDenominatorOptimizer.optimize(ast, SOURCE, options, null, -1, 0, compiler, environment,
                    edits, evidence, diagnostics, work);
                assertTrue(edits.isEmpty());
                assertTrue(evidence.isEmpty());
                assertFalse(diagnostics.isEmpty());
            }
        }
    }

    private static String replaceOnce(String source, String before, String after) {
        int position = source.indexOf(before);
        assertTrue(position >= 0, before);
        return source.substring(0, position) + after + source.substring(position + before.length());
    }

    @ParameterizedTest
    @ValueSource(strings = { "modPow(BigInteger.valueOf(exponent), ", "dx.modInverse(", "dy.modInverse(" })
    void preservesNullReceiverWhenReadingTheSameFieldOnAnotherInstance(String access) throws Exception {
        String original = SOURCE.replace("private final BigInteger modulus;",
                "private static final RationalMap PEER = null; private final BigInteger modulus;")
            .replace(access + "this.modulus)", access + "RationalMap.PEER.modulus)");
        String generated = apply(original, true);
        // Modulus 101, input 1, and weight 2 take the fast path for a valid mapping.
        assertEquals(NullPointerException.class.getName(), execute(original, "map").get(1));
        assertEquals(NullPointerException.class.getName(), execute(generated, "map").get(1));
        assertFalse(generated.contains("mathDenominatorInverse"), generated);
    }

    @Test void keepsEarlyClassInitializationFailure() throws Exception {
        String duringInitialization = SOURCE.replace("private static final BigInteger[] N = { BigInteger.ONE, BigInteger.TWO };", "")
            .replace("private static final BigInteger[] X", """
                private static final BigInteger[] N = { BigInteger.ONE, BigInteger.TWO };
                static { new RationalMap(BigInteger.valueOf(101)).map(BigInteger.ONE, BigInteger.ONE); }
                private static final BigInteger[] X""");
        String generated = apply(duringInitialization, true);
        assertTrue(generated.contains("mathDenominatorInverse"), generated);
        assertEquals(execute(duringInitialization, "map"), execute(generated, "map"));
    }

    @Test void combinesTwoVerifiedMethodsInOneOwner() throws Exception {
        int helper = SOURCE.indexOf("private BigInteger horner");
        String second = SOURCE.substring(SOURCE.indexOf("BigInteger[] map"), helper)
            .replace("BigInteger[] map(", "BigInteger[] mapAgain(");
        String twoMethods = SOURCE.substring(0, helper) + second + SOURCE.substring(helper);
        String generated = apply(twoMethods, true);
        assertTrue(generated.contains("mathDenominatorCoefficients_"), generated);
        assertEquals(execute(twoMethods, "mapAgain"), execute(generated, "mapAgain"));
    }

    private List<String> execute(String source, String name) throws Exception {
        Path folder = Files.createTempDirectory(temporary, "rationals");
        Path javaSource = Files.writeString(folder.resolve("RationalMap.java"), source, StandardCharsets.UTF_8);
        assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null, "--release", "17", "-d", folder.toString(), javaSource.toString()));
        try (var loader = new URLClassLoader(new URL[] { folder.toUri().toURL() }, ClassLoader.getPlatformClassLoader())) {
            Class<?> type;
            try {
                type = Class.forName("RationalMap", true, loader);
            } catch (ExceptionInInitializerError failure) {
                return List.of("initialization:" + failure.getCause().getClass().getName());
            }
            var constructor = type.getDeclaredConstructor(BigInteger.class);
            constructor.setAccessible(true);
            var method = type.getDeclaredMethod(name, BigInteger.class, BigInteger.class);
            method.setAccessible(true);
            var outcomes = new ArrayList<String>();
            for (int p : new int[] { 101, 103, 100, 0, -101 }) {
                Object receiver = constructor.newInstance(BigInteger.valueOf(p));
                for (BigInteger input : new BigInteger[] { BigInteger.ZERO, BigInteger.ONE, BigInteger.valueOf(34),
                        BigInteger.valueOf(-67), BigInteger.ONE.shiftLeft(128), new AlternateInteger(), null }) {
                    try {
                        outcomes.add(Arrays.toString((BigInteger[])method.invoke(receiver, input, BigInteger.TWO)));
                    } catch (InvocationTargetException failure) {
                        var cause = failure.getCause();
                        outcomes.add(cause.getClass().getName() + (cause instanceof ArithmeticException ? cause.getMessage() : ""));
                    }
                }
            }
            return List.copyOf(outcomes);
        }
    }

    private static final class AlternateInteger extends BigInteger {
        private static final long serialVersionUID = 1L;
        AlternateInteger() { super("5"); }
        @Override public BigInteger modPow(BigInteger exponent, BigInteger modulus) {
            return super.modPow(exponent, modulus).add(ONE).mod(modulus);
        }
    }

    @Test void rejectsAChangedTableOrAnUnauditedTableUse() throws Exception {
        String modified = SOURCE.replace("valueOf(86)", "valueOf(87)");
        assertFalse(apply(modified, true).contains("mathDenominatorInverse"));
        String escaping = SOURCE.replace("private final BigInteger modulus;",
            "static BigInteger[] table() { return X; } private final BigInteger modulus;");
        assertFalse(apply(escaping, true).contains("mathDenominatorInverse"));
        assertFalse(apply(SOURCE, false).contains("mathDenominatorInverse"));
    }

    private static CompilationUnit parse(String source, Map<String, String> compiler) {
        var parser = ASTParser.newParser(AST.getJLSLatest());
        parser.setSource(source.toCharArray());
        parser.setUnitName("RationalMap.java");
        parser.setEnvironment(new String[0], new String[0], new String[0], true);
        parser.setResolveBindings(true);
        parser.setCompilerOptions(compiler);
        return (CompilationUnit)parser.createAST(null);
    }

    private static String apply(String source, boolean optIn) throws Exception {
        var compiler = StrictCompilerOptions.allWarnings(17);
        var ast = parse(source, compiler);
        assertFalse(Arrays.stream(ast.getProblems()).anyMatch(IProblem::isError), () -> Arrays.toString(ast.getProblems()));
        var options = options(optIn);
        var environment = new MathematicalAnalysis.SourceEnvironment("RationalMap.java", List.of(), List.of(), List.of(), compiler);
        var analysis = MathematicalAnalysis.analyze(ast, source, options, null, -1, 0, environment);
        var edit = analysis.newEdit();
        var provenance = GeneratedSourceDiagnostics.edits(edit);
        var document = new Document(source);
        edit.apply(document);
        String generated = document.get();
        GeneratedSourceDiagnostics.verify(ast, source, parse(generated, compiler), generated, provenance, null);
        return generated;
    }

    private static MathCleanUpOptions options(boolean optIn) {
        var base = new MathCleanUpOptions(true, Set.of(NumericKind.BIG_INTEGER), SafetyProfile.PRESERVE_JAVA,
            OptimizationGoal.LOWER_ESTIMATED_RUNTIME, 12_000_000, 20_000, false, 17, List.of(), optIn);
        var profile = new HashMap<>(base.toMap());
        profile.put(MathCleanUpOptions.TIMEOUT_SECONDS, "20");
        return MathCleanUpOptions.parse(profile, 17);
    }
}
