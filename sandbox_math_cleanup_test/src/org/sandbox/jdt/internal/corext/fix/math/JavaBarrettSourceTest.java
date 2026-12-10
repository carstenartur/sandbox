/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.internal.corext.fix.math;

import static org.junit.jupiter.api.Assertions.*;
import java.math.BigInteger;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import javax.tools.ToolProvider;
import org.eclipse.jdt.core.dom.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.sandbox.jdt.math.tests.StrictCompilerOptions;
import de.regelsuche.sdk.optimization.*;

class JavaBarrettSourceTest {
    @TempDir Path directory;
    private static MathCleanUpOptions options() {
        return new MathCleanUpOptions(true, Set.of(NumericKind.BIG_INTEGER), SafetyProfile.PRESERVE_JAVA,
            OptimizationGoal.LOWER_ESTIMATED_RUNTIME, 2_000_000, 20_000, false, 8, List.of(), true,
            MathCleanUpOptions.ExplanationMode.NONE, 30);
    }
    private static String source(int p) {
        return """
            import java.math.BigInteger;
            public final class ResidualKernel {
                public static final BigInteger MODULUS = BigInteger.valueOf(MODULUS_VALUE);
                public static final BigInteger FACTOR = BigInteger.ONE.shiftLeft(SHIFT_VALUE).divide(MODULUS);
                private static final int WIDTH = WIDTH_VALUE;
                public static BigInteger fold(BigInteger argument) {
                    BigInteger estimate = argument.multiply(FACTOR).shiftRight(2 * WIDTH);
                    BigInteger rest = argument.subtract(estimate.multiply(MODULUS));
                    if (rest.compareTo(MODULUS) >= 0) { rest = rest.subtract(MODULUS); }
                    if (rest.compareTo(MODULUS) >= 0) rest = rest.subtract(MODULUS);
                    return rest;
                }
            }
            """.replace("MODULUS_VALUE", Integer.toString(p)).replace("SHIFT_VALUE", Integer.toString(2 * BigInteger.valueOf(p).bitLength()))
                .replace("WIDTH_VALUE", Integer.toString(BigInteger.valueOf(p).bitLength()));
    }

    @Test void actualRenamedKernelsExecuteAtEveryBoundaryAndProjectTheSameRemainder() throws Exception {
        for (int p : new int[] {2, 43, 45, 57, 64}) {
            String source = source(p); var ast = parse(source); var settings = options();
            try (var _ = JavaSourceContext.open(ast, source, environment(), null, settings)) {
                var work = new JavaValueSourceSummary.Work(settings.workBudget(), settings, () -> false);
                var session = new JavaValueSourceSummary.Session(ast, settings, work);
                var binding = method(ast); BigInteger modulus = BigInteger.valueOf(p);
                Path output = Files.createTempDirectory(directory, "compiled-");
                assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null, "--release", "8", "-Xlint:all,-options", "-Werror",
                    "-d", output.toString(), directory.resolve("ResidualKernel.java").toString()));
                try (var loader = new URLClassLoader(new java.net.URL[] {output.toUri().toURL()}, null)) {
                    var actual = loader.loadClass("ResidualKernel").getMethod("fold", BigInteger.class);
                    for (BigInteger input : List.of(BigInteger.ZERO, BigInteger.ONE, modulus.subtract(BigInteger.ONE), modulus,
                            modulus.add(BigInteger.ONE), modulus.multiply(modulus), modulus.multiply(modulus).shiftLeft(1).subtract(BigInteger.ONE))) {
                        assertEquals(input.mod(modulus), actual.invoke(null, input));
                        var argument = JavaExpressions.literal(input);
                        var projected = session.invoke(binding, null, List.of(new JavaValueSourceSummary.Scalar(argument)));
                        assertEquals(JavaExpressions.operation(NumericKind.BIG_INTEGER, NumericOperation.MOD, argument,
                            JavaExpressions.literal(modulus)), JavaValueSourceSummary.scalar(projected));
                    }
                }
                for (BigInteger invalid : List.of(BigInteger.ONE.negate(), modulus.multiply(modulus).shiftLeft(1)))
                    assertThrows(IllegalArgumentException.class, () -> session.invoke(binding, null,
                        List.of(new JavaValueSourceSummary.Scalar(JavaExpressions.literal(invalid)))));
                assertThrows(IllegalArgumentException.class, () -> session.invoke(binding, null, List.of(session.input("unknown"))));
            }
        }
    }

    @Test void wrongConstantsGuardsBindingsEffectsAndDynamicMetadataReject() throws Exception {
        String original = source(57);
        for (String invalid : List.of(original.replace("shiftLeft(12)", "shiftLeft(11)"), original.replace("WIDTH = 6", "WIDTH = 5"),
                original.replace(">= 0", "> 0"), original.replace("rest.subtract(MODULUS)", "rest.add(MODULUS)"),
                original.replace("estimate.multiply(MODULUS)", "argument.multiply(MODULUS)"),
                original.replace("return rest;", "return estimate;"),
                original.replace("{ rest = rest.subtract(MODULUS); }", "{ System.out.print(rest); rest = rest.subtract(MODULUS); }"),
                original.replace("public static BigInteger fold", "public static synchronized BigInteger fold"),
                original.replace("argument.multiply(FACTOR)", "argument.multiply(metadata())")
                    .replace("public static BigInteger fold", "private static BigInteger metadata() { return FACTOR; } public static BigInteger fold"),
                original.replace(">= 0", ">= receiver().ZERO").replace("public static BigInteger fold",
                    "private static final int ZERO = 0; private static ResidualKernel receiver() { System.out.print(1); return null; } public static BigInteger fold"))) {
            var ast = parse(invalid); var settings = options();
            try (var _ = JavaSourceContext.open(ast, invalid, environment(), null, settings)) {
                var work = new JavaValueSourceSummary.Work(settings.workBudget(), settings, () -> false);
                var session = new JavaValueSourceSummary.Session(ast, settings, work);
                assertThrows(IllegalArgumentException.class, () -> session.invoke(method(ast), null,
                    List.of(new JavaValueSourceSummary.Scalar(JavaExpressions.literal(BigInteger.valueOf(57))))), invalid);
            }
        }
    }

    @Test void workAndCancellationStopBeforeGrantingTheSourceProjection() throws Exception {
        String source = source(43); var ast = parse(source); var settings = options();
        try (var _ = JavaSourceContext.open(ast, source, environment(), null, settings)) {
            for (var work : List.of(new JavaValueSourceSummary.Work(0, settings, () -> false),
                    new JavaValueSourceSummary.Work(settings.workBudget(), settings, () -> true))) {
                var session = new JavaValueSourceSummary.Session(ast, settings, work);
                assertThrows(IllegalArgumentException.class, () -> session.invoke(method(ast), null,
                    List.of(new JavaValueSourceSummary.Scalar(JavaExpressions.literal(BigInteger.ZERO)))));
            }
        }
    }

    @Test void unresolvedKernelCallRejectsWithTheSourceBindingReason() throws Exception {
        String source = source(43).replace(".shiftRight(2 * WIDTH)", ".missingShift(2 * WIDTH)");
        var ast = parseWithDiagnostics(source); var settings = options();
        assertTrue(Arrays.stream(ast.getProblems()).anyMatch(problem -> problem.isError()));
        var declaration = Arrays.stream(((TypeDeclaration) ast.types().getFirst()).getMethods())
            .filter(method -> method.getName().getIdentifier().equals("fold")).findFirst().orElseThrow();
        assertNotNull(declaration.resolveBinding());
        var quotient = (VariableDeclarationStatement) declaration.getBody().statements().getFirst();
        var call = (MethodInvocation) ((VariableDeclarationFragment) quotient.fragments().getFirst()).getInitializer();
        assertNull(call.resolveMethodBinding());
        try (var _ = JavaSourceContext.open(ast, source, environment(), null, settings)) {
            var work = new JavaValueSourceSummary.Work(settings.workBudget(), settings, () -> false);
            var session = new JavaValueSourceSummary.Session(ast, settings, work);
            var rejection = assertThrows(IllegalArgumentException.class, () -> JavaBarrettSource.inspect(declaration, session, work));
            assertEquals("BARRETT_SOURCE_JDK_BINDING", rejection.getMessage());
        }
    }

    private static IMethodBinding method(CompilationUnit ast) {
        return Arrays.stream(((TypeDeclaration) ast.types().getFirst()).getMethods())
            .filter(method -> method.getName().getIdentifier().equals("fold")).findFirst().orElseThrow().resolveBinding();
    }
    private CompilationUnit parse(String source) throws Exception {
        var ast = parseWithDiagnostics(source);
        assertTrue(Arrays.stream(ast.getProblems()).noneMatch(problem -> problem.isError()), () -> Arrays.toString(ast.getProblems())); return ast;
    }
    private CompilationUnit parseWithDiagnostics(String source) throws Exception {
        Files.writeString(directory.resolve("ResidualKernel.java"), source);
        var parser = ASTParser.newParser(AST.getJLSLatest()); parser.setSource(source.toCharArray()); parser.setUnitName(environment().unitName());
        parser.setEnvironment(new String[0], new String[] {directory.toString()}, new String[] {"UTF-8"}, true);
        parser.setCompilerOptions(StrictCompilerOptions.allWarnings(8)); parser.setResolveBindings(true);
        return (CompilationUnit) parser.createAST(null);
    }
    private MathematicalAnalysis.SourceEnvironment environment() {
        return new MathematicalAnalysis.SourceEnvironment(directory.resolve("ResidualKernel.java").toString(), List.of(), List.of(directory.toString()),
            List.of("UTF-8"), StrictCompilerOptions.allWarnings(8));
    }
}
