/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.internal.corext.fix.math;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.eclipse.jdt.core.dom.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class JavaTableKernelMethodTest {
    private static final String SOURCE = """
            class Ocean {
              byte[][] rows = {};
              void process() { interchangeKernel(rows, rows, rows, 1, rows, 1, 0, 1); }
              private static void interchangeKernel(byte[][] t, byte[][] c, byte[][] x, int n,
                      byte[][] y, int m, int offset, int end) {}
            }
            """;
    private static JavaValueSourceSummary.Work work() {
        return new JavaValueSourceSummary.Work(300_000, JavaArrayStoreTest.options(), () -> false);
    }

    @Test void acceptsOnlyTheNextPrivateStaticDeclarationAndExactArrayAndScalarSignature() {
        assertEquals("interchangeKernel", findTarget(SOURCE).getName().getIdentifier());
        assertEquals("interchangeKernel", findTarget(SOURCE.replace("process() { interchangeKernel", "process() { Ocean.interchangeKernel"))
                .getName().getIdentifier());
        for (String s : List.of(
                SOURCE.replace("private static void", "public static void"),
                SOURCE.replace("private static void", "private void"),
                SOURCE.replace("private static void", "@Deprecated private static void"),
                SOURCE.replace("private static void", "private static <T> void"),
                SOURCE.replace("int offset, int end) {}", "int offset, int end) throws RuntimeException {}"),
                SOURCE.replace("private static void", "int barrier; private static void"),
                SOURCE.replace("void process() { interchangeKernel", "void process() { this.interchangeKernel"),
                SOURCE.replace("int offset, int end) {}", "int offset, long end) {}"),
                SOURCE.replace("byte[][] t,", "byte[] t,").replace("interchangeKernel(rows, rows", "interchangeKernel(rows[0], rows"),
                SOURCE.replace("int offset, int end) {}", "int offset, int... end) {}"),
                SOURCE.replace("int offset, int end) {}", "int offset, int end) {} private static void interchangeKernel() {}"))) {
            assertThrows(IllegalArgumentException.class, () -> findTarget(s), s);
        }
    }

    private static MethodDeclaration findTarget(String source) {
        var unit = JavaArrayStoreTest.parse(source);
        var calls = new ArrayList<MethodInvocation>();
        unit.accept(new ASTVisitor() {
            @Override public boolean visit(MethodInvocation call) { calls.add(call); return true; }
        });
        var call = calls.getFirst();
        var method = JavaTableKernelMethod.host((Statement)call.getParent(), work());
        return JavaTableKernelMethod.target(call, method, work());
    }

    @Test void allowsNamedTopLevelAndStaticMemberMethodsAndDeclinesOtherLexicalHosts() {
        assertEquals("go", markerHost("class Sample { void go(){;} }").getName().getIdentifier());
        assertEquals("go", markerHost("class Sample { static class Member { void go(){;} } }").getName().getIdentifier());
        for (String s : List.of(
                "class Sample { class Inner { void go(){;} } }",
                "class Sample { void owner(){ class Local { void go(){;} } } }",
                "class Sample { Object a = new Object(){ void go(){;} }; }",
                "class Sample { void owner(){ Runnable r = () -> {;}; } }",
                "class Sample { static {;} }",
                "class Sample { Sample(){;} }",
                "interface Sample { default void go(){;} }",
                "enum Sample { A; void go(){;} }")) {
            assertThrows(IllegalArgumentException.class, () -> markerHost(s), s);
        }
    }

    private static MethodDeclaration markerHost(String source) {
        var unit = JavaArrayStoreTest.parse(source);
        var statements = new ArrayList<EmptyStatement>();
        unit.accept(new ASTVisitor() {
            @Override public boolean visit(EmptyStatement statement) { statements.add(statement); return false; }
        });
        return JavaTableKernelMethod.host(statements.getFirst(), work());
    }

    @Test void avoidsDirectInheritedImportedAndLexicallyReferencedNames(@TempDir Path root) throws Exception {
        var names = Files.createDirectories(root.resolve("helper")).resolve("Names.java");
        Files.writeString(names, "package helper; public class Names { public static void interchangeKernel3() {} }",
				StandardCharsets.UTF_8);
        String source = """
                import static helper.Names.*;
                class Parent { protected void interchangeKernel() {} }
                class Ocean extends Parent {
                  int interchangeKernel2;
                  void go() { int interchangeKernel4 = 1; interchangeKernel3(); }
                }
                """;
        var unit = NormalizedScalarObservationTest.parse(source, root.toString());
        var method = ((TypeDeclaration)unit.types().get(1)).getMethods()[0];
        assertEquals("interchangeKernel5", JavaTableKernelMethod.freshName(method, work()));
        // Also reserve unused members of a star import. The spelling no longer appears anywhere in this unit.
        source = source.replace("interchangeKernel3();", "");
        unit = NormalizedScalarObservationTest.parse(source, root.toString());
        method = ((TypeDeclaration)unit.types().get(1)).getMethods()[0];
        assertEquals("interchangeKernel5", JavaTableKernelMethod.freshName(method, work()));
    }
}
