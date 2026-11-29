/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.internal.corext.fix.math;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import org.eclipse.jdt.core.dom.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.sandbox.jdt.math.tests.StrictCompilerOptions;

class JavaFieldPrefixDefinitionsTest {
    @TempDir Path sources;

    @Test void returnsTheBoundInitializerAndOnlyStraightLineLocalsBeforeTheBlankFinalWrite() {
        String fields = """
                static final BigInteger inline = BigInteger.TWO;
                static final BigInteger later;
                static { BigInteger later = BigInteger.ZERO; later = BigInteger.TEN; }
                static {
                    BigInteger a = inline;
                    final BigInteger b = a.add(BigInteger.ONE);
                    later = b.negate();
                    if (later == null) throw new AssertionError();
                }
                static BigInteger mutable = BigInteger.ZERO;
                final BigInteger instance = BigInteger.ZERO;
                """;
        examine(fields, (site, owner, context) -> {
            var inline = JavaFieldPrefixDefinitions.of(site, field(owner,"inline"));
            assertTrue(inline.locals().isEmpty());
            assertEquals("BigInteger.TWO", inline.value().toString());
            var later = JavaFieldPrefixDefinitions.of(site, field(owner,"later"));
            assertEquals(List.of("a","b"), later.locals().stream().map(s ->
                    ((VariableDeclarationFragment)s.fragments().getFirst()).getName().getIdentifier()).toList());
            assertEquals("b.negate()", later.value().toString());
            assertThrows(IllegalArgumentException.class, () -> JavaFieldPrefixDefinitions.of(site, field(owner,"mutable")));
            assertThrows(IllegalArgumentException.class, () -> JavaFieldPrefixDefinitions.of(site, field(owner,"instance")));
        });
    }

    @Test void rejectsConditionalNestedIndirectAndMutableLocalDefinitions() {
        for (String initialization : List.of(
                "static { if (System.nanoTime() > 0) value = BigInteger.ONE; else value = BigInteger.TWO; }",
                "static { { value = BigInteger.ONE; } }",
                "static final boolean other = (value = BigInteger.ONE) != null;",
                "static { System.nanoTime(); value = BigInteger.ONE; }",
                "static { BigInteger x = BigInteger.ONE; BigInteger y = (x = BigInteger.TWO); value = y; }")) {
            examine("static final BigInteger value; " + initialization, (site, owner, context) ->
                    assertThrows(IllegalArgumentException.class, () -> JavaFieldPrefixDefinitions.of(site, field(owner,"value")), initialization));
        }
    }

    @Test void theDefiningInitializerScanSharesTheCallersRemainingWork() {
        examine("static final BigInteger value; static { BigInteger a = BigInteger.ONE; value = a; }",
                (site, owner, context) -> {
                    site.work.charge(site.work.remaining() - 2);
                    var exhausted = assertThrows(JavaValueSourceSummary.WorkLimitExceeded.class,
                            () -> JavaFieldPrefixDefinitions.of(site, field(owner, "value")));
                    assertEquals("VALUE_WORK_LIMIT", exhausted.getMessage());
                });
    }

    @Test void anExternalBlankFinalIncludesItsInitializersSourceReceipt() throws Exception {
        Path sibling = sources.resolve("Holder.java");
        String external = "class Holder { static final int field; static { int arg = 2; field = arg + 3; } }";
        Files.writeString(sibling, external, StandardCharsets.UTF_8);
        examine("static final int alias = Holder.field;", (site, owner, context) -> {
            var variable = (VariableDeclarationFragment)site.unit.findDeclaringNode(field(owner,"alias"));
            var binding = (IVariableBinding)((Name)variable.getInitializer()).resolveBinding();
            var result = JavaFieldPrefixDefinitions.of(site, binding);
            assertEquals(1, result.locals().size());
            assertEquals("arg + 3", result.value().toString());
            assertTrue(site.dependencies().stream().anyMatch(r -> r.sha256().equals(MathematicalAnalysis.digest(external))));
            var checkpoint = context.checkpoint();
            assertDoesNotThrow(checkpoint::requireCurrent);
            assertDoesNotThrow(() -> Files.writeString(sibling, external.replace("+ 3", "+ 4")));
            assertThrows(IllegalArgumentException.class, checkpoint::requireCurrent);
        });
    }

    private interface Check { void accept(JavaGuardedFieldSource site, TypeDeclaration owner, JavaSourceContext context); }

    private void examine(String members, Check check) {
        String source = FieldObservedProgramTest.SOURCE.replace("static boolean deliver", members + "\nstatic boolean deliver");
        var unit = NormalizedScalarObservationTest.parse(source, sources.toString());
        var options = NormalizedScalarObservationTest.OPTIONS;
        var work = new JavaValueSourceSummary.Work(options.workBudget(), options, () -> false);
        var owner = (TypeDeclaration)unit.types().getFirst();
        var root = Arrays.stream(owner.getMethods()).filter(m -> m.getName().getIdentifier().equals("recover")).findFirst().orElseThrow();
        var env = new MathematicalAnalysis.SourceEnvironment("Ocean.java",List.of(),List.of(sources.toString()),List.of(),
                StrictCompilerOptions.allWarnings(17));
        try (var context = JavaSourceContext.open(unit, source, env, null, options)) {
            JavaSourceContext.valueWork(unit, work);
            var site = new JavaGuardedFieldSource(unit, source, root, false, false, work);
            check.accept(site, owner, context);
        }
    }

    private static IVariableBinding field(TypeDeclaration owner, String name) {
        return Arrays.stream(owner.resolveBinding().getDeclaredFields()).filter(f -> f.getName().equals(name)).findFirst().orElseThrow();
    }
}
