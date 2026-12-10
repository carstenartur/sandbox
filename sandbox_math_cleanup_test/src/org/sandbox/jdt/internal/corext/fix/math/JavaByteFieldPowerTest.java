/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.internal.corext.fix.math;

import static org.junit.jupiter.api.Assertions.*;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.tools.ToolProvider;
import org.eclipse.jdt.core.JavaCore;
import org.eclipse.jdt.core.dom.*;
import org.eclipse.jface.text.Document;
import org.eclipse.text.edits.TextEdit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import de.regelsuche.sdk.optimization.*;

class JavaByteFieldPowerTest {
    @TempDir Path directory;
    private static final String SOURCE = """
        public final class Sample {
            public enum Choice { FIRST, SECOND }
            private final int modulus;
            public Sample(Choice choice) {
                switch (choice) {
                case FIRST: modulus = 0x11b; break;
                case SECOND: modulus = 0x11d; break;
                default: throw new IllegalArgumentException("choice");
                }
            }
            byte product(int first, int second) {
                int sum = 0;
                for (int bit = 0; bit < 8; bit++) {
                    sum ^= first & -(second & 1);
                    second >>>= 1;
                    int high = (first >>> 7) & 1;
                    first = ((first << 1) ^ (modulus & -high)) & 255;
                }
                return (byte) sum;
            }
            public byte exponentiate(int first, byte exponent) {
                int product = 1;
                for (int bit = 0; bit < 8; bit++) {
                    if ((exponent & (1 << bit)) != 0) {
                        product = product(product & 255, first & 255);
                    }
                    first = product(first & 255, first & 255);
                }
                return (byte) product;
            }
        }
        """;

    @Test void ordinaryAnalysisApplyUndoAndAllBytePowers() throws Exception {
        var result = analyze(SOURCE, options(), -1);
        assertEquals(1, result.evidence().stream().filter(JavaByteFieldPowerOptimizer::isRegion).count(), result.diagnostics().toString());
        var document = new Document(SOURCE);
        var undo = result.newEdit().apply(document, TextEdit.CREATE_UNDO);
        String optimized = document.get();
        try (var before = compile("before", SOURCE); var after = compile("after", optimized)) {
            Class<?> old = before.loadClass("Sample"), changed = after.loadClass("Sample");
            Object[] leftChoices = before.loadClass("Sample$Choice").getEnumConstants();
            Object[] rightChoices = after.loadClass("Sample$Choice").getEnumConstants();
            for (int polynomial = 0; polynomial < 2; polynomial++) {
                Object a = old.getConstructors()[0].newInstance(leftChoices[polynomial]);
                Object b = changed.getConstructors()[0].newInstance(rightChoices[polynomial]);
                var first = old.getMethod("exponentiate", int.class, byte.class);
                var second = changed.getMethod("exponentiate", int.class, byte.class);
                for (int base = 0; base < 256; base++) for (int exponent = 0; exponent < 256; exponent++)
                    assertEquals(first.invoke(a, base, (byte) exponent), second.invoke(b, base, (byte) exponent));
                for (int base : new int[] {Integer.MIN_VALUE, -256, -1, 256, 511, Integer.MAX_VALUE})
                    assertEquals(first.invoke(a, base, (byte) 254), second.invoke(b, base, (byte) 254));
            }
        }
        undo.apply(document);
        assertEquals(SOURCE, document.get());
        assertFalse(analyze(optimized, options(), -1).evidence().stream().anyMatch(JavaByteFieldPowerOptimizer::isRegion));
    }

    @Test void namesAndAnotherIrreduciblePolynomialDoNotAuthorizeOrBlockArithmetic() throws Exception {
        String renamed = SOURCE.replace("modulus", "value").replace("first", "mathByte1")
            .replace("second", "mathByteSquare").replace("product", "blend").replace("exponentiate", "turn")
            .replace("0x11d", "0x187");
        var result = analyze(renamed, options(), -1);
        assertTrue(result.evidence().stream().anyMatch(JavaByteFieldPowerOptimizer::isRegion), result.diagnostics().toString());
        var output = new Document(renamed); result.newEdit().apply(output);
        try (var ignored = compile("renamed", output.get())) { assertNotNull(ignored.loadClass("Sample")); }
    }

    @Test void rejectsEffectsWrongFieldPartialConstructionAndVirtualDispatch() throws Exception {
        for (String invalid : List.of(SOURCE.replace("final class Sample", "class Sample"),
                SOURCE.replace("private final int", "private int"), SOURCE.replace("0x11d", "0x105"),
                SOURCE.replace("first >>> 7", "first >>> 6"), SOURCE.replace("second >>>= 1", "second >>= 1"),
                SOURCE.replace("return (byte) sum", "System.nanoTime(); return (byte) sum"),
                SOURCE.replace("byte product", "synchronized byte product"),
                SOURCE.replace("switch (choice)", "escape(this); switch (choice)").replace("byte product", "static void escape(Object x) {} byte product"),
                SOURCE.replace("final class Sample", "final class Sample implements java.io.Serializable"))) {
            var result = analyze(invalid, options(), -1);
            assertFalse(result.evidence().stream().anyMatch(JavaByteFieldPowerOptimizer::isRegion), invalid);
        }
        var disabled = new MathCleanUpOptions(true, Set.of(NumericKind.BYTE, NumericKind.INT), SafetyProfile.PRESERVE_JAVA,
            OptimizationGoal.LOWER_ESTIMATED_RUNTIME, 2_000_000, 2000, false, 17, List.of(), false);
        assertFalse(analyze(SOURCE, disabled, -1).evidence().stream().anyMatch(JavaByteFieldPowerOptimizer::isRegion));
        assertFalse(analyze(SOURCE, options(), SOURCE.indexOf("byte product")).evidence().stream().anyMatch(JavaByteFieldPowerOptimizer::isRegion));
    }

    @Test void independentlyChecksGeneratedChainSquareGuardAndOriginalFallback() throws Exception {
        var result = analyze(SOURCE, options(), -1);
        var region = result.evidence().stream().filter(JavaByteFieldPowerOptimizer::isRegion).findFirst().orElseThrow();
        var document = new Document(SOURCE); result.newEdit().apply(document);
        String generated = document.get();
        for (String mutated : List.of(generated.replace("== 254", "== 253"), generated.replace("(27 &", "(26 &"),
                generated.replace("return (byte) mathByte_12", "return (byte) mathByte_1"),
                generated.replace("int product = 1", "int product = 0"))) {
            assertNotEquals(generated, mutated);
            String replacement = mutated.substring(region.offset(), region.offset() + region.replacement().length() + mutated.length() - generated.length());
            var plan = new JavaSourceRewritePlan("Sample.java", JavaComputationTask.hash(SOURCE), SOURCE.length(),
                region.offset(), region.length(), List.of(), List.of(), Map.of(),
                List.of(new JavaSourceRewritePlan.Change(region.offset(), region.length(), JavaComputationTask.hash(region.original()), replacement)));
            var rebound = new MathematicalAnalysis.VerifiedRegion(region.offset(), region.length(), region.proof(), null,
                region.original(), replacement, null, plan);
            assertThrows(IllegalArgumentException.class, () -> {
                var original = parse(SOURCE); var after = parse(mutated);
                try (var context = JavaSourceContext.open(original, SOURCE, environment(), null, options())) {
                    assertNotNull(context);
                    JavaByteFieldPowerOptimizer.verifyCombined(original, SOURCE, after, mutated, rebound, List.of(), options(),
                        new JavaValueSourceSummary.Work(options().workBudget(), options(), () -> false));
                }
            });
        }
    }

    @Test void rejectsMutableLoopControlsAndParenthesizedWrites() throws Exception {
        int fixture = 0;
        for (String invalid : List.of(
                SOURCE.replace("sum ^= first", "(bit) = 7; sum ^= first"), //$NON-NLS-1$ //$NON-NLS-2$
                SOURCE.replace("second >>>= 1", "(second) >>>= 1"), //$NON-NLS-1$ //$NON-NLS-2$
                SOURCE.replace("for (int bit = 0; bit < 8; bit++) {", //$NON-NLS-1$
                    "int limit = 8; for (int bit = 0; bit < limit; bit++) { (limit) = 7;"))) { //$NON-NLS-1$
            try (var compiled = compile("loop-control-" + fixture++, invalid)) { //$NON-NLS-1$
                compiled.loadClass("Sample"); //$NON-NLS-1$
                assertFalse(analyze(invalid, options(), -1).evidence().stream().anyMatch(JavaByteFieldPowerOptimizer::isRegion));
            }
        }
    }

    @Test void sourceBindingsAreFreshAndSmallBudgetDoesNotEmit() {
        var tooSmall = new MathCleanUpOptions(true, Set.of(NumericKind.BYTE, NumericKind.INT), SafetyProfile.PRESERVE_JAVA,
            OptimizationGoal.LOWER_ESTIMATED_RUNTIME, 1000, 100, false, 17, List.of(), true);
        assertFalse(analyze(SOURCE, tooSmall, -1).evidence().stream().anyMatch(JavaByteFieldPowerOptimizer::isRegion));
    }

    @Test void promotedIntOperationsRequireExplicitIntKind() {
        var byteOnly = new MathCleanUpOptions(true, Set.of(NumericKind.BYTE), SafetyProfile.PRESERVE_JAVA,
            OptimizationGoal.LOWER_ESTIMATED_RUNTIME, 2_000_000, 2000, false, 17, List.of(), true);
        assertFalse(analyze(SOURCE, byteOnly, -1).evidence().stream().anyMatch(JavaByteFieldPowerOptimizer::isRegion));
    }

    private static MathCleanUpOptions options() {
        return new MathCleanUpOptions(true, Set.of(NumericKind.BYTE, NumericKind.INT), SafetyProfile.PRESERVE_JAVA,
            OptimizationGoal.LOWER_ESTIMATED_RUNTIME, 2_000_000, 2000, false, 17, List.of(), true);
    }
    private static Map<String, String> compiler() {
        var result = new HashMap<String, String>(); JavaCore.setComplianceOptions("17", result); return result;
    }
    private MathematicalAnalysis.SourceEnvironment environment() {
        return new MathematicalAnalysis.SourceEnvironment("Sample.java", List.of(), List.of(directory.toString()), List.of(), compiler());
    }
    private CompilationUnit parse(String source) {
        var parser = ASTParser.newParser(AST.getJLSLatest());
        parser.setEnvironment(new String[0], new String[] {directory.toString()}, null, true);
        parser.setResolveBindings(true); parser.setUnitName("Sample.java"); parser.setCompilerOptions(compiler()); parser.setSource(source.toCharArray());
        var unit = (CompilationUnit) parser.createAST(null);
        assertTrue(Arrays.stream(unit.getProblems()).noneMatch(problem -> problem.isError()), () -> Arrays.toString(unit.getProblems()));
        return unit;
    }
    private MathematicalAnalysis.Analysis analyze(String source, MathCleanUpOptions options, int selection) {
        return MathematicalAnalysis.analyze(parse(source), source, options, null, selection, 0, environment());
    }
    private URLClassLoader compile(String name, String source) throws Exception {
        Path root = Files.createDirectory(directory.resolve(name));
        Path file = Files.writeString(root.resolve("Sample.java"), source);
        assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null, "--release", "8", "-Xlint:all,-options", "-Werror", "-d", root.toString(), file.toString()));
        return new URLClassLoader(new URL[] {root.toUri().toURL()}, ClassLoader.getPlatformClassLoader());
    }
}
