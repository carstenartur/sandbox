/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.internal.corext.fix.math;

import static org.junit.jupiter.api.Assertions.*;

import java.util.EnumSet;
import java.util.List;
import org.eclipse.core.runtime.NullProgressMonitor;
import org.eclipse.jdt.core.SourceRange;
import org.eclipse.jdt.core.dom.ASTVisitor;
import org.eclipse.jdt.core.dom.VariableDeclarationFragment;
import org.junit.jupiter.api.Test;
import org.sandbox.functional.core.model.UlrExpression;

import de.regelsuche.ast.iteration.TableXorReduction.Axis;
import de.regelsuche.ast.iteration.TableXorReduction.Storage;
import de.regelsuche.sdk.optimization.NumericKind;
import de.regelsuche.sdk.optimization.OptimizationGoal;
import de.regelsuche.sdk.optimization.SafetyProfile;

class JavaByteTableAccumulationTest {
    private static final String SOURCE = """
        class Sample {
          static byte[][] mutable;
          void apply(byte[][] c, byte[][] x, byte[][] y, int m, int n, int from, int size) {
            byte[][] cells = mutable;
            for (int j = 0; j < m; j++) {
              byte[] out = y[j];
              byte[] co = c[j];
              for (int q = from; q < from + size; ++q) {
                int sum = 0;
                for (int k = 0; k < n; ++k) {
                  byte[] data = x[k];
                  byte[] row = cells[co[k] & 255];
                  sum ^= row[data[q] & 0xff];
                }
                out[q] = (byte) sum;
              }
            }
          }
        }
        """;
    private static final MathCleanUpOptions OPTIONS = new MathCleanUpOptions(true,
            EnumSet.of(NumericKind.BYTE, NumericKind.INT), SafetyProfile.PRESERVE_JAVA,
            OptimizationGoal.LOWER_ESTIMATED_RUNTIME, 1_000_000, 20_000, false, 17, List.of());

    @Test void normalAnalysisReturnsTypedFullRegionAndExactAccessOrder() {
        var ast = JavaArrayStoreTest.parse(SOURCE);
        var result = MathematicalAnalysis.analyze(ast, SOURCE, OPTIONS, new NullProgressMonitor(), -1, 0);
        assertEquals(1, result.byteTableAccumulations().size(), result.diagnostics().toString());
        var region = result.byteTableAccumulations().getFirst();
        assertTrue(result.diagnostics().stream().anyMatch(d -> d.code().equals("BYTE_TABLE_XOR_REDUCTION")
                && d.offset() == region.sourceStart() && d.length() == region.sourceLength()));
        assertFalse(region.editAuthorized());
        assertEquals("UNVERIFIED_TABLE", region.fieldClassification());
        assertEquals(JavaByteTableAccumulation.Aliasing.MAY_ALIAS, region.aliasing());
        assertEquals(JavaByteTableAccumulation.Element.BYTE_ROW, region.accessSchedule().getFirst().element());
        assertEquals(JavaByteTableAccumulation.Element.BYTE, region.accessSchedule().getLast().element());
        assertEquals(result.sourceDigest(), region.sourceSha256());
        assertEquals(SOURCE.indexOf("for (int j"), region.sourceStart());
        assertTrue(SOURCE.substring(region.sourceStart(), region.sourceStart() + region.sourceLength()).endsWith("\n    }"));
        assertEquals(List.of(Axis.OUTPUT, Axis.POSITION, Axis.INPUT), region.loopOrder());
        assertEquals(Storage.ZERO_XOR_REDUCE_THEN_STORE, region.storage());
        assertEquals(4, region.arrayBindings().size());
        var end = assertInstanceOf(UlrExpression.Binary.class, region.loops().get(1).endExclusive());
        assertEquals(UlrExpression.Overflow.WRAP, end.overflow());
        assertEquals(List.of("y[j]", "c[j]", "x[k]", "co[k]", "cells[co[k] & 255]", "data[q]", "row[data[q] & 0xff]", "out[q]"),
                region.accessSchedule().stream().map(e -> SOURCE.substring(e.sourceStart(), e.sourceStart() + e.sourceLength())).toList());
        assertEquals(List.of(1, 1, 3, 3, 3, 3, 3, 2), region.accessSchedule().stream().map(JavaByteTableAccumulation.Access::loopDepth).toList());
        assertEquals(1, region.accessSchedule().stream().filter(e -> e.kind() == JavaByteTableAccumulation.AccessKind.ARRAY_WRITE).count());
    }

    @Test void independentlyReplaysGuardTailIndexBindingsAndEveryOriginalRead() {
        var before = JavaArrayStoreTest.parse(SOURCE);
        var result = MathematicalAnalysis.analyze(before, SOURCE, OPTIONS, new NullProgressMonitor(), -1, 0);
        assertTrue(result.evidence().stream().noneMatch(r -> r.orderedInputPrefix() != null));
        assertTrue(result.diagnostics().stream().anyMatch(d -> d.code().equals("ORDERED_INPUT_PREFIX_AVAILABLE")));
        var explicit = new java.util.HashMap<>(OPTIONS.toMap());
        explicit.put(MathCleanUpOptions.ORDERED_INPUT_PREFIX, "true");
        var requested = MathematicalAnalysis.analyze(before, SOURCE, MathCleanUpOptions.parse(explicit, 17), null, -1, 0);
        var receipt = requested.evidence().stream().filter(r -> r.orderedInputPrefix() != null).findFirst().orElseThrow();
        String emitted = receipt.replacement();
        for (var change : List.of(
                List.of("if (n >= 4)", "if (n >= 3)"),
                List.of("n >= 4 ? 4 : 0", "n >= 4 ? 3 : 0"),
                List.of("n >= 4 ? 4 : 0", "m >= 4 ? 4 : 0"),
                List.of("x[1]", "x[2]"),
                List.of("co[2]", "co[3]"),
                List.of("data[q]", "data[j]"),
                List.of("sum ^=", "sum |="))) {
            String changed = emitted.replace(change.getFirst(), change.getLast());
            assertNotEquals(emitted, changed);
            String source = SOURCE.substring(0, receipt.offset()) + changed + SOURCE.substring(receipt.offset() + receipt.length());
            var after = JavaArrayStoreTest.parse(source);
            var work = new JavaValueSourceSummary.Work(100_000, OPTIONS, () -> false);
            assertThrows(IllegalArgumentException.class, () -> JavaOrderedInputPrefix.replay(before, after,
                    receipt.orderedInputPrefix(), receipt.offset(), changed.length(), work), change.toString());
        }
    }

    @Test void guardedInterchangeReplaysBindingsGuardedKernelAndFallback() {
        var values = new java.util.HashMap<>(OPTIONS.toMap());
        values.put(MathCleanUpOptions.TABLE_LOOP_INTERCHANGE, "true");
        var options = MathCleanUpOptions.parse(values, 17);
        // Neither the Java names nor the package identify a known encoder.
        // Loop bounds are restricted to immutable-in-region int parameters. Use a colliding parameter
        // name so fresh emitted locals must remain distinct from that declaration.
        String input = SOURCE.replace("int n,", "int tableSafe,").replace("k < n;", "k < tableSafe;");
        var before = JavaArrayStoreTest.parse(input);
        int selection = input.indexOf("for (");
        int until = input.lastIndexOf('}', input.lastIndexOf('}') - 1);
        var result = MathematicalAnalysis.analyze(before, input, options, null, selection, until - selection);
        var receipt = result.evidence().stream().filter(r -> r.tableLoopInterchange() != null).findFirst()
                .orElseThrow(() -> new AssertionError(result.diagnostics()));
        String replacement = receipt.replacement();
        assertTrue(replacement.contains("boolean tableSafe2"));
        assertEquals(List.of(Axis.INPUT, Axis.OUTPUT, Axis.POSITION), receipt.tableLoopInterchange().plan().target().order());
        for (var edit : List.of(
                List.of("tableEnd > from", "tableEnd >= from"),
                List.of("destRow != c[tablePeer]", "destRow == c[tablePeer]"),
                List.of("cells[lookup].length >= 256", "cells[lookup].length >= 255"),
                List.of("byte[] initialRow = x[0]", "byte[] initialRow = x[1]"),
                List.of("int tableI = 1;", "int tableI = 2;"),
                List.of("destRow[tableP] ^=", "destRow[tableP] |="),
                List.of("sum ^= row", "sum |= row"))) {
            String bad = replacement.replace(edit.getFirst(), edit.getLast());
            assertNotEquals(replacement, bad);
            var after = JavaArrayStoreTest.parse(input.substring(0, receipt.offset()) + bad
                    + input.substring(receipt.offset() + receipt.length()));
            var work = new JavaValueSourceSummary.Work(options.workBudget(), options, () -> false);
            assertThrows(IllegalArgumentException.class, () -> JavaTableLoopInterchange.replay(before, after,
                    receipt.tableLoopInterchange(), receipt.offset(), bad.length(), work));
        }
        String generated = input.substring(0, receipt.offset()) + replacement + input.substring(receipt.offset() + receipt.length());
        values.put(MathCleanUpOptions.ORDERED_INPUT_PREFIX, "true");
        var both = MathCleanUpOptions.parse(values, 17);
        var repeated = MathematicalAnalysis.analyze(JavaArrayStoreTest.parse(generated), generated, both, null, -1, 0);
        assertTrue(repeated.evidence().stream().noneMatch(r -> r.tableLoopInterchange() != null || r.orderedInputPrefix() != null));
    }

    @Test void isolatedKernelBindsEveryArgumentAndEveryParameter() throws Exception {
        var values = new java.util.HashMap<>(OPTIONS.toMap());
        values.put(MathCleanUpOptions.TABLE_LOOP_INTERCHANGE, "true");
        var options = MathCleanUpOptions.parse(values, 17);
        var before = JavaArrayStoreTest.parse(SOURCE);
        var result = MathematicalAnalysis.analyze(before, SOURCE, options, null, -1, 0);
        var receipt = result.evidence().stream().filter(e -> e.tableLoopInterchange() != null).findFirst()
                .orElseThrow(() -> new AssertionError(result.diagnostics()));
        assertNotNull(receipt.tableLoopInterchange().kernel());
        assertEquals(2, result.replacements().size());
        var document = new org.eclipse.jface.text.Document(SOURCE);
        var undo = result.newEdit().apply(document);
        String generated = document.get();
        assertTrue(generated.contains("interchangeKernel(cells, c, x, n, y, m, from, tableEnd)"));
        undo.apply(document);
        assertEquals(SOURCE, document.get());
        for (var edit : List.of(
                List.of("interchangeKernel(cells, c, x", "interchangeKernel(c, cells, x"),
                List.of("y, m, from, tableEnd", "y, n, from, tableEnd"),
                List.of("y, m, from, tableEnd", "y, m, from, size"),
                List.of("byte[] initialRow = inputs[0]", "byte[] initialRow = outputs[0]"),
                List.of("int tableI = 1;", "int tableI = 2;"),
                List.of("destRow[tableP] ^=", "destRow[tableP] |="),
                List.of("sum ^= row", "sum |= row"))) {
            String changed = generated.replace(edit.getFirst(), edit.getLast());
            assertNotEquals(generated, changed);
            int callLength = receipt.replacement().replace(edit.getFirst(), edit.getLast()).length();
            assertThrows(IllegalArgumentException.class, () -> JavaTableLoopInterchange.replay(before,
                    JavaArrayStoreTest.parse(changed), receipt.tableLoopInterchange(), receipt.offset(), callLength,
                    new JavaValueSourceSummary.Work(options.workBudget(), options, () -> false)), edit.toString());
        }
    }

    @Test void distinctClassesAndTwoMethodsInOneClassRoundTripWithoutDuplicateMembers() throws Exception {
        int begin = SOURCE.indexOf("  void apply");
        int end = SOURCE.lastIndexOf('}');
        String repeated = SOURCE.substring(0, end) + SOURCE.substring(begin, end).replace("void apply", "void again") + "}\n"
                + SOURCE.replace("class Sample", "class Second");
        var values = new java.util.HashMap<>(OPTIONS.toMap());
        values.put(MathCleanUpOptions.TABLE_LOOP_INTERCHANGE, "true");
        var options = MathCleanUpOptions.parse(values, 17);
        var environment = new MathematicalAnalysis.SourceEnvironment("Sample.java", List.of(), List.of(), List.of());
        var first = MathematicalAnalysis.analyze(JavaArrayStoreTest.parse(repeated), repeated, options, null, -1, 0, environment);
        var receipts = first.evidence().stream().filter(e -> e.tableLoopInterchange() != null).toList();
        assertEquals(3, receipts.size(), first.diagnostics().toString());
        assertEquals(2, receipts.stream().filter(e -> e.tableLoopInterchange().kernel() != null).count());
        var document = new org.eclipse.jface.text.Document(repeated);
        var undo = first.newEdit().apply(document);
        String generated = document.get();
        var next = MathematicalAnalysis.analyze(JavaArrayStoreTest.parse(generated), generated, options, null, -1, 0, environment);
        assertTrue(next.replacements().isEmpty(), next.replacements().toString());
        undo.apply(document);
        assertEquals(repeated, document.get());
    }

    @Test void aShadowedJdkNamespaceCannotIntroduceCallsToUserCode() {
        String shadow = SOURCE.replace("static byte[][] mutable;", """
                static byte[][] mutable;
                static final Namespace java = new Namespace();
                static class Namespace { final Namespace util = this; final Namespace Objects = this;
                  boolean nonNull(Object ignored) { throw new AssertionError(); } }
                """);
        var values = new java.util.HashMap<>(OPTIONS.toMap());
        values.put(MathCleanUpOptions.TABLE_LOOP_INTERCHANGE, "true");
        var result = MathematicalAnalysis.analyze(JavaArrayStoreTest.parse(shadow), shadow, MathCleanUpOptions.parse(values, 17), null, -1, 0);
        assertEquals(1, result.byteTableAccumulations().size());
        assertTrue(result.evidence().stream().noneMatch(r -> r.tableLoopInterchange() != null));
    }

    @Test void annotatedBodyAndNonlocalBoundKeepTheirOriginalSource() {
        for (var source : List.of(SOURCE.replace("byte[] data =", "/* required source attribution */ byte[] data ="),
                SOURCE.replace("k < n", "k < n + 1"))) {
            var explicit = new java.util.HashMap<>(OPTIONS.toMap());
            explicit.put(MathCleanUpOptions.ORDERED_INPUT_PREFIX, "true");
            var analysis = MathematicalAnalysis.analyze(JavaArrayStoreTest.parse(source), source, MathCleanUpOptions.parse(explicit, 17), null, -1, 0);
            assertTrue(analysis.evidence().stream().noneMatch(r -> r.orderedInputPrefix() != null));
        }
    }

    @Test void staleSelectionsProtectionAndNumericKindsGateRecognition() {
        var ast = JavaArrayStoreTest.parse(SOURCE);
        var stale = MathematicalAnalysis.analyze(ast, SOURCE.replace("0xff", "0xfe"), OPTIONS, null, -1, 0);
        assertTrue(stale.byteTableAccumulations().isEmpty());
        int target = SOURCE.indexOf("sum ^=");
        assertTrue(MathematicalAnalysis.analyze(ast, SOURCE, OPTIONS, null, -1, 0, null,
                List.of(new SourceRange(target, 1))).byteTableAccumulations().isEmpty());
        assertTrue(MathematicalAnalysis.analyze(ast, SOURCE, OPTIONS, null, SOURCE.indexOf("void apply"), 1).byteTableAccumulations().isEmpty());
        assertTrue(MathematicalAnalysis.analyze(ast, SOURCE, JavaArrayStoreTest.options(), null, -1, 0).byteTableAccumulations().isEmpty());
    }

    @Test void relatedSyntaxCannotHideDifferentIndexingValuesOrObservableEffects() {
        for (var change : List.of(
                List.of("sum ^=", "sum +="), List.of("sum = 0", "sum = 1"), List.of("k = 0", "k = 1"),
                List.of("x[k]", "x[j]"), List.of("co[k]", "co[q]"), List.of("data[q]", "data[k]"),
                List.of("0xff", "0x7f"), List.of("cells[co", "mutable[co"),
                List.of("byte[] data = x[k];", "byte[] extra = c[k]; byte[] data = x[k];"),
                List.of("int sum = 0;", "int sum = 0; x[0] = out;"),
                List.of("k < n", "k <= n"), List.of("k < n", "k < n--"),
                List.of("out[q] = (byte) sum", "out[q] ^= (byte) sum"),
                List.of("out[q] = (byte) sum", "out[q] = (byte) (sum + 1)"))) {
            String source = SOURCE.replace(change.get(0), change.get(1));
            assertNotEquals(SOURCE, source);
            var ast = JavaArrayStoreTest.parse(source);
            var candidates = new JavaByteTableAccumulation.Candidates(OPTIONS);
            ast.accept(new ASTVisitor() {
                @Override public boolean visit(VariableDeclarationFragment declaration) {
                    candidates.consider(declaration);
                    return true;
                }
            });
            var work = new JavaValueSourceSummary.Work(OPTIONS.workBudget(), OPTIONS, () -> false);
            assertTrue(candidates.find(ast, MathematicalAnalysis.digest(source), -1, 0, List.of(), work).isEmpty(), change.toString());
        }
    }
}
