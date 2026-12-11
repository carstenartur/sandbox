/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.internal.corext.fix.math;

import static org.junit.jupiter.api.Assertions.*;

import de.regelsuche.sdk.optimization.*;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.tools.ToolProvider;
import org.eclipse.core.runtime.NullProgressMonitor;
import org.eclipse.jdt.core.JavaCore;
import org.eclipse.jdt.core.dom.*;
import org.eclipse.jface.text.Document;
import org.eclipse.text.edits.TextEdit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Checked source semantics, ordinary optimizer selection and separately compiled Java. */
class JavaBinaryFieldSourceRoundTripTest {
    @TempDir Path temporary;

    @Test void fieldPowerUsesSharedSearchAndActualJavaReplay() throws Exception {
        String source = source(8, 283, "fieldPower(input, 7)");
        var fixture = fixture(source, options(2_000_000, true));
        var result = analyze(fixture, new NullProgressMonitor());
        assertTrue(result.changed(), result.diagnostics().toString());
        String generated = apply(source, result);
        assertFalse(generated.contains("de.regelsuche"));
        assertTrue(result.evidence().stream().allMatch(region -> region.cost().estimatedRuntimeImprovement()));
        Method before = compile(source), after = compile(generated);
        for (int input = -256; input < 512; input++) {
            int expected = power(input, 7, 8, 283);
            assertEquals(expected, before.invoke(null, input));
            assertEquals(expected, after.invoke(null, input));
        }
    }

    @Test void aSingleSquareReplaysWithoutAnyMultiplyInTheReplacement() throws Exception {
        String source = source(8, 285, "fieldProduct(input, input)");
        var result = analyze(fixture(source, options(2_000_000, true)), new NullProgressMonitor());
        assertTrue(result.changed(), result.diagnostics().toString());
        String generated = apply(source, result);
        String body = generated.substring(generated.indexOf("int compute"), generated.indexOf("private static"));
        assertFalse(body.contains("fieldProduct("), body);
        assertTrue(body.contains("^"), body);
        Method before = compile(source), after = compile(generated);
        for (int input = 0; input <= 255; input++) {
            assertEquals(product(input, input, 8, 285), after.invoke(null, input));
            assertEquals(before.invoke(null, input), after.invoke(null, input));
        }
    }

    @Test void degreesNamesZeroAndNormalizationRetainTheExactPolynomialRepresentation() throws Exception {
        int[] polynomials = {7, 11, 19, 37, 67, 131, 283};
        for (int degree = 2; degree <= 8; degree++) {
            int polynomial = polynomials[degree - 2], exponent = (1 << degree) - 2;
            String source = source(degree, polynomial, "fieldPower(input, " + exponent + ")")
                    .replace("fieldProduct", "combine").replace("fieldPower", "raise")
                    .replace("accumulated", "answer").replace("step", "cursor");
            var result = analyze(fixture(source, options(2_000_000, true)), new NullProgressMonitor());
            assertTrue(result.changed(), "degree " + degree + ": " + result.diagnostics());
            Method before = compile(source), after = compile(apply(source, result));
            for (int input = -1; input < 1 << degree; input++) {
                assertEquals(power(input, exponent, degree, polynomial), before.invoke(null, input));
                assertEquals(before.invoke(null, input), after.invoke(null, input));
            }
            for (int input : new int[]{Integer.MIN_VALUE, Integer.MAX_VALUE})
                assertEquals(before.invoke(null, input), after.invoke(null, input));
        }
        for (int exponent : new int[]{0, 1}) {
            String source = source(8, 283, "fieldPower(input, " + exponent + ")");
            var result = analyze(fixture(source, options(2_000_000, true)), new NullProgressMonitor());
            assertTrue(result.changed(), result.diagnostics().toString());
            Method after = compile(apply(source, result));
            for (int input : new int[]{Integer.MIN_VALUE, -1, 0, 1, 256, Integer.MAX_VALUE})
                assertEquals(exponent == 0 ? 1 : input & 255, after.invoke(null, input));
        }
    }

    @Test void nestedHelperInputIsMaterializedBeforeItsColumnMap() throws Exception {
        String source = source(8, 283, "fieldProduct(fieldProduct(input, 3), fieldProduct(input, 3))");
        var result = analyze(fixture(source, options(2_000_000, true)), new NullProgressMonitor());
        assertTrue(result.changed(), result.diagnostics().toString());
        String generated = apply(source, result);
        String body = generated.substring(generated.indexOf("int compute"), generated.indexOf("int reference"));
        assertEquals(1, body.split("fieldProduct\\(", -1).length - 1, body);
        Method before = compile(source), after = compile(generated);
        for (int input = -128; input <= 255; input++) assertEquals(before.invoke(null, input), after.invoke(null, input));
    }

    @Test void composedInputsAndMultipleOutputsKeepNormalJavaSemantics() throws Exception {
        String expression = "fieldPower(input + 1, 7)";
        String one = source(8, 283, expression);
        String multiple = one.replace("int result = " + expression + ";", """
                int first = fieldPower(input + 1, 7);
                int second = fieldPower(input + 1, 15);
                int result = first ^ second;
                """);
        for (String source : List.of(one, multiple)) {
            var result = analyze(fixture(source, options(2_000_000, true)), new NullProgressMonitor());
            assertTrue(result.changed(), result.diagnostics().toString());
            Method before = compile(source), after = compile(apply(source, result));
            for (int input : new int[]{Integer.MIN_VALUE, -257, -1, 0, 3, 255, 256, Integer.MAX_VALUE})
                assertEquals(before.invoke(null, input), after.invoke(null, input));
        }
    }

    @Test void arrayReadsRetainExceptionsAndUnusedCaptureWarningsDecline() throws Exception {
        for (int exponent : new int[]{0, 7}) {
            String source = source(8, 283, "fieldPower(input[0], " + exponent + ")").replace("compute(int input)", "compute(int[] input)");
            var result = analyze(fixture(source, options(2_000_000, true)), new NullProgressMonitor());
            if (exponent == 0) {
                assertFalse(result.changed());
                assertTrue(result.diagnostics().stream().anyMatch(d -> d.message().startsWith("GENERATED_DIAGNOSTIC_INTRODUCED")), result.diagnostics().toString());
            } else assertTrue(result.changed(), result.diagnostics().toString());
            Method before = compile(source, int[].class), after = compile(apply(source, result), int[].class);
            assertEquals(power(-7, exponent, 8, 283), after.invoke(null, (Object) new int[]{-7}));
            for (int[] input : new int[][]{null, new int[0]}) {
                Throwable original = assertThrows(InvocationTargetException.class, () -> before.invoke(null, (Object) input)).getCause();
                Throwable replacement = assertThrows(InvocationTargetException.class, () -> after.invoke(null, (Object) input)).getCause();
                assertEquals(original.getClass(), replacement.getClass());
            }
        }
    }

    @Test void mutatedKernelsUnknownExponentsAndEffectsCannotAssertAField() {
        String source = source(8, 283, "fieldPower(input, 7)");
        for (String changed : List.of(source.replace("^ (283 &", "^ (257 &"),
                source.replace("left &= 255", "left &= 254"), source.replace("left >>> 7", "left >>> 6"),
                source.replace("step < 8", "step < 7"), source.replace("right >>>=", "right >>="),
                source.replace("return accumulated;", "System.nanoTime(); return accumulated;"),
                source.replace("private static int fieldProduct", "private synchronized static int fieldProduct"),
                source.replace("fieldPower(input, 7)", "fieldPower(input, input)"),
                source.replace("fieldPower(input, 7)", "fieldPower(input, -1)"),
                source.replace("fieldPower(input, 7)", "fieldPower(input, 256)"))) {
            var fixture = fixture(changed, options(2_000_000, true));
            try (var context = JavaSourceContext.open(fixture.unit(), changed, fixture.environment(), null, fixture.options())) {
                assertNull(JavaBinaryFieldSource.resolve(fixture.unit(), firstCall(fixture.unit())), changed);
                assertTrue(context.takeWork() > 0);
            }
            assertFalse(analyze(fixture, new NullProgressMonitor()).changed(), changed);
        }
    }

    @Test void qualifiedConstantsCannotLoseEvaluationOrClassInitializationEffects() {
        String source = source(8, 283, "fieldPower(input, 7)").replace("public class Calculation {", """
                public class Calculation {
                    static final int DEGREE = 8, MASK = 255, POLYNOMIAL = 283;
                    static Calculation NULL; Calculation member;
                    static Calculation next() { throw new RuntimeException(); }
                """);
        for (String qualifier : List.of("next().", "NULL.member.", "NULL.")) {
            for (String changed : List.of(source.replace("step < 8", "step < " + qualifier + "DEGREE"),
                    source.replace("&= 255", "&= " + qualifier + "MASK"),
                    source.replace("(283 &", "(" + qualifier + "POLYNOMIAL &"))) {
                var fixture = fixture(changed, options(2_000_000, true));
                try (var context = JavaSourceContext.open(fixture.unit(), changed, fixture.environment(), null, fixture.options())) {
                    assertNull(JavaBinaryFieldSource.resolve(fixture.unit(), firstCall(fixture.unit())), changed);
                    context.checkpoint().requireCurrent();
                }
            }
        }
        String qualified = source.replace("fieldPower(input, 7)", "next().fieldPower(input, 7)");
        assertFalse(analyze(fixture(qualified, options(2_000_000, true)), new NullProgressMonitor()).changed());
    }

    @Test void missingConsentBudgetCancellationAndNewCompilerWarningsDecline() {
        String source = source(8, 283, "fieldPower(input, 7)");
        assertFalse(analyze(fixture(source, options(2_000_000, false)), new NullProgressMonitor()).changed());
        assertFalse(analyze(fixture(source, options(1_000, true)), new NullProgressMonitor()).changed());
        var monitor = new NullProgressMonitor(); monitor.setCanceled(true);
        assertFalse(analyze(fixture(source, options(2_000_000, true)), monitor).changed());
        String soleUse = source.replace("    public static int reference(int input, int exponent) { return fieldPower(input, exponent); }\n", "");
        var result = analyze(fixture(soleUse, options(2_000_000, true)), new NullProgressMonitor());
        assertFalse(result.changed());
        assertTrue(result.diagnostics().stream().anyMatch(d -> d.message().startsWith("GENERATED_DIAGNOSTIC_INTRODUCED")), result.diagnostics().toString());
        String ordinary = source(8, 283, "input * input");
        assertFalse(analyze(fixture(ordinary, options(2_000_000, true)), new NullProgressMonitor()).changed());
    }

    @Test void independentReplayRejectsColumnMutationAndChargesFailedJavaParsing() {
        String source = source(8, 283, "fieldProduct(input, input)");
        var fixture = fixture(source, options(2_000_000, true));
        try (var context = JavaSourceContext.open(fixture.unit(), source, fixture.environment(), null, fixture.options())) {
            var extraction = new JavaComputationExtractor().extractRuntime(fixture.unit(), source, fixture.options());
            var region = extraction.regions().stream().filter(r -> r.start() == source.indexOf("int result =")).findFirst().orElseThrow();
            var request = new OptimizationRequest(region.plan(), region.trace(), fixture.options().kinds(), ComputationOptimizer.SEMANTICS_REVISION,
                    region.assumptions(), fixture.options().safety(), fixture.options().goal(), fixture.options().optimizationBudget(2_000_000), CheckedPolicy.NONE);
            var candidate = assertInstanceOf(OptimizationResult.Candidate.class, new ComputationOptimizer().optimize(request, () -> false,
                    new JavaCandidateRanking(request, region, fixture.options(), source)));
            var emission = new JavaComputationEmitter().emit(candidate.prepared(), region.inputNames(), region.reservedNames(), 17,
                    Map.of(), Map.of(), region.fieldBindings());
            JavaEmissionVerifier.verify(request, candidate, emission, region, fixture.options(), () -> false, context, 2_000_000);
            context.takeWork();
            String output = emission.outputValues().values().iterator().next();
            assertTrue(output.contains("27 &"), output);
            var changed = new JavaComputationEmitter.Emission(emission.statements(),
                    Map.of(emission.outputValues().keySet().iterator().next(), output.replace("27 &", "26 &")));
            assertThrows(IllegalArgumentException.class,
                    () -> JavaEmissionVerifier.verify(request, candidate, changed, region, fixture.options(), () -> false, context, 2_000_000));
            assertTrue(context.takeWork() > 0, "Failed semantic replay retains its source work");
            var invalid = new JavaComputationEmitter.Emission("int = ;\n", emission.outputValues());
            assertThrows(IllegalArgumentException.class,
                    () -> JavaEmissionVerifier.verify(request, candidate, invalid, region, fixture.options(), () -> false, context, 2_000_000));
            assertTrue(context.takeWork() > 0, "Parsing failure keeps the reserve charged before createAST");
        }
    }

    @Test void replayAliasesShareTheRemainingAccountAndAreRemovedOnClose() {
        String source = source(8, 283, "fieldPower(input, 7)");
        var fixture = fixture(source, options(2_000_000, true));
        var fresh = fixture(source, fixture.options()).unit();
        try (var context = JavaSourceContext.open(fixture.unit(), source, fixture.environment(), null, fixture.options())) {
            context.reserveReplay(20, 30);
            try (var scope = context.replay(fresh, 10)) {
                assertTrue(JavaSourceContext.chargeSourceWork(scope.ast(), 8));
                assertFalse(JavaSourceContext.chargeSourceWork(scope.ast(), 3));
            }
            assertFalse(JavaSourceContext.chargeSourceWork(fresh, 1));
            assertEquals(28, context.takeWork());
            assertThrows(IllegalArgumentException.class, () -> context.reserveReplay(10, 9));
            assertEquals(0, context.takeWork());
        }
    }

    private static MethodInvocation firstCall(CompilationUnit unit) {
        var calls = new ArrayList<MethodInvocation>();
        unit.accept(new ASTVisitor() { @Override public boolean visit(MethodInvocation call) { calls.add(call); return true; } });
        return calls.getFirst();
    }

    private static MathCleanUpOptions options(long work, boolean optIn) {
        return new MathCleanUpOptions(true, Set.of(NumericKind.INT), SafetyProfile.PRESERVE_JAVA,
                OptimizationGoal.LOWER_ESTIMATED_RUNTIME, work, 20_000, false, 17, List.of(), optIn);
    }
    private static Fixture fixture(String source, MathCleanUpOptions options) {
        var compiler = new HashMap<String, String>(); JavaCore.setComplianceOptions("17", compiler);
        var environment = new MathematicalAnalysis.SourceEnvironment("Calculation.java", List.of(), List.of(), List.of(), compiler);
        var parser = ASTParser.newParser(AST.getJLSLatest());
        parser.setKind(ASTParser.K_COMPILATION_UNIT); parser.setSource(source.toCharArray());
        parser.setUnitName(environment.unitName()); parser.setEnvironment(new String[0], new String[0], null, true);
        parser.setResolveBindings(true); parser.setCompilerOptions(compiler);
        var unit = (CompilationUnit) parser.createAST(null);
        assertTrue(java.util.Arrays.stream(unit.getProblems()).noneMatch(problem -> problem.isError()), source);
        return new Fixture(source, unit, options, environment);
    }
    private record Fixture(String source, CompilationUnit unit, MathCleanUpOptions options, MathematicalAnalysis.SourceEnvironment environment) { }
    private static MathematicalAnalysis.Analysis analyze(Fixture fixture, NullProgressMonitor monitor) {
        int start = fixture.source().indexOf("int first =");
        if (start < 0) start = fixture.source().indexOf("int result =");
        return MathematicalAnalysis.analyze(fixture.unit(), fixture.source(), fixture.options(), monitor, start,
                fixture.source().indexOf("private static") - start, fixture.environment());
    }
    private static String apply(String source, MathematicalAnalysis.Analysis analysis) throws Exception {
        var document = new Document(source);
        var undo = analysis.newEdit().apply(document, TextEdit.CREATE_UNDO);
        String generated = document.get(); undo.apply(document); assertEquals(source, document.get());
        return generated;
    }
    private Method compile(String source) throws Exception { return compile(source, int.class); }
    private Method compile(String source, Class<?> parameterType) throws Exception {
        Path directory = Files.createTempDirectory(temporary, "field-source-");
        Path file = directory.resolve("Calculation.java"); Files.writeString(file, source);
        assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null,
                "--release", "17", "-Xlint:all", "-Werror", "-d", directory.toString(), file.toString()), source);
        try (var loader = new URLClassLoader(new java.net.URL[]{directory.toUri().toURL()}, null)) {
            return loader.loadClass("Calculation").getMethod("compute", parameterType);
        }
    }
    private static int product(int x, int y, int degree, int polynomial) {
        long convolution = 0; int mask = (1 << degree) - 1;
        for (int bit = 0; bit < degree; bit++) if (((y & mask) & (1 << bit)) != 0) convolution ^= (long) (x & mask) << bit;
        for (int bit = 2 * degree - 2; bit >= degree; bit--) if ((convolution & (1L << bit)) != 0) convolution ^= (long) polynomial << (bit - degree);
        return (int) convolution;
    }
    private static int power(int input, int exponent, int degree, int polynomial) {
        int result = 1;
        for (int count = 0; count < exponent; count++) result = product(result, input, degree, polynomial);
        return result;
    }
    private static String source(int degree, int polynomial, String expression) {
        int mask = (1 << degree) - 1;
        return """
                public class Calculation {
                    public static int compute(int input) {
                        int result = ${expression};
                        return result;
                    }
                    public static int reference(int input, int exponent) { return fieldPower(input, exponent); }
                    private static int fieldProduct(int left, int right) {
                        left &= ${mask}; right &= ${mask};
                        int accumulated = 0;
                        for (int step = 0; step < ${degree}; step++) {
                            accumulated ^= left & -(right & 1);
                            right >>>= 1;
                            int carry = (left >>> ${shift}) & 1;
                            left = ((left << 1) ^ (${polynomial} & -carry)) & ${mask};
                        }
                        return accumulated;
                    }
                    private static int fieldPower(int value, int exponent) {
                        int accumulated = 1;
                        for (int bit = 0; bit < 8; bit++) {
                            if ((exponent & (1 << bit)) != 0) accumulated = fieldProduct(accumulated, value);
                            value = fieldProduct(value, value);
                        }
                        return accumulated;
                    }
                }
                """.replace("${expression}", expression).replace("${mask}", Integer.toString(mask))
                .replace("${degree}", Integer.toString(degree)).replace("${shift}", Integer.toString(degree - 1))
                .replace("${polynomial}", Integer.toString(polynomial));
    }
}
