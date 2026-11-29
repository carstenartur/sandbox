/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.internal.corext.fix.math;

import static org.junit.jupiter.api.Assertions.*;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.eclipse.jdt.core.JavaCore;
import org.eclipse.jdt.core.dom.*;
import org.junit.jupiter.api.Test;

class JavaFieldObserverEffectsTest {
    private static final String ARRAY = "private static final int[] COEFFICIENT = {1, 2};";
    private static final String READ = "static int term(int[] data) { return data[0]; }";
    private static final String LOOP = "int s = 0; for (int i=0; i<3; i++) {s += data[i];} return s;";
    private static final String BODY = ARRAY + READ + """
        final int[] data;
        Bag(int x) { this.data = new int[]{x,x,x}; }
        int sample() {
            if (data[0] == 31) throw new IllegalStateException("range");
            return term(COEFFICIENT) + data[0];
        }
        Bag change(Bag other) {return new Bag(other.data[0] ^ data[1]);}
        """;

    @Test void acceptsPrivateReadOnlyStorageAndFreshProductWithPrepublicationFallback() {
        assertEquals(JavaFieldObserverEffects.ResultKind.PRIMITIVE, inspect(BODY,"sample").kind());
        var product = inspect(BODY, "change");
        assertEquals(JavaFieldObserverEffects.ResultKind.FRESH_PRODUCT, product.kind());
        assertEquals(List.of("data"), product.fields().stream().map(IVariableBinding::getName).toList());
        assertEquals(JavaFieldObserverEffects.ResultKind.PRIMITIVE, inspect(BODY + "int loop() {" + LOOP + "}", "loop").kind());
    }

    @Test void rejectsEscapesAndWritesOutsideTheSelectedMethod() {
        for (String extra : List.of(
                "static int[] escape() {return COEFFICIENT;}",
                "static native void touchStorage();",
                "static void damage(){term2(COEFFICIENT);} static void term2(int[] p){p[0]++;}",
                "static void alias(){int[] p=COEFFICIENT; p[0]=8;}",
                "static void alter() {COEFFICIENT[0] ^= 7;}")) {
            assertThrows(IllegalArgumentException.class, () -> inspect(BODY + extra,"sample"));
        }
        assertThrows(IllegalArgumentException.class, () -> inspect(BODY.replace("private static final int[]", "static final int[]"), "sample"));
    }

    @Test void rejectsBorrowedWritesReturnsFinalizersAndUnboundedLoops() {
        for (String patch : List.of(
                BODY.replace("return new Bag(other.data[0] ^ data[1]);", "other.data[0]++; return new Bag(1);"),
                BODY.replace("return new Bag(other.data[0] ^ data[1]);", "return other;"),
                BODY + "protected void finalize() { System.out.print(1); }",
                BODY.replace("return new Bag(other.data[0] ^ data[1]);", LOOP.replace("s += data[i];","i--;").replace("return s;", "return new Bag(s);")))) {
            assertThrows(IllegalArgumentException.class, () -> inspect(patch, "change"));
        }
    }

    @Test void rejectsConditionalClassInitializationThatCanThrow() {
        String observe = "int look() {return data[0] > 4 ? Extra.value() : 0;}";
        String before = GuardedQuadraticRootSourceTest.ORIGINAL;
        String helper = "final class Extra {static int value() { return n; } static final int n = ";
        assertEquals(JavaFieldObserverEffects.ResultKind.PRIMITIVE, inspect(before + helper + "2;}", BODY + observe, "look").kind());
        assertThrows(IllegalArgumentException.class, () -> inspect(before + helper
            + "init(); static int init() {throw new IllegalStateException();}}", BODY + observe, "look"));
    }

    private static JavaFieldObserverEffects.Result inspect(String body, String methodName) {
        return inspect(GuardedQuadraticRootSourceTest.ORIGINAL, body, methodName);
    }

    private static JavaFieldObserverEffects.Result inspect(String prefix, String body, String methodName) {
        String source = prefix + "final class Bag {" + body + "}";
        var compiler = JavaCore.getOptions();
        JavaCore.setComplianceOptions("17", compiler);
        var parser = ASTParser.newParser(AST.getJLSLatest());
        parser.setEnvironment(new String[0],new String[0],null,true);
        parser.setUnitName("Ocean.java"); parser.setCompilerOptions(compiler); parser.setResolveBindings(true); parser.setSource(source.toCharArray());
        var ast = (CompilationUnit)parser.createAST(null);
        assertFalse(Arrays.stream(ast.getProblems()).anyMatch(problem -> problem.isError()), () -> Arrays.toString(ast.getProblems()));
        var opts = MathCleanUpOptions.parse(Map.of(MathCleanUpOptions.CLEANUP,"true",MathCleanUpOptions.WORK_BUDGET,"10000000"),17);
        var env = new MathematicalAnalysis.SourceEnvironment("Ocean.java",List.of(),List.of(),List.of(),compiler);
        try (var context = JavaSourceContext.open(ast, source, env, null, opts)) {
            assertNotNull(context);
            var work = new JavaValueSourceSummary.Work(10000000,opts,()->false);
            var root = find((TypeDeclaration)ast.types().getFirst(), "recover");
            var site = new JavaGuardedFieldSource(ast,source,root,false,false,work);
            var method = find((TypeDeclaration)ast.types().getLast(), methodName);
            return new JavaFieldObserverEffects(site).inspect(method.resolveBinding());
        }
    }

    private static MethodDeclaration find(TypeDeclaration type, String name) {
        return Arrays.stream(type.getMethods()).filter(method -> method.getName().getIdentifier().equals(name)).findFirst().orElseThrow();
    }
}
