/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.internal.corext.fix.math;

import static org.junit.jupiter.api.Assertions.*;

import java.util.EnumSet;
import java.util.List;

import org.eclipse.jdt.core.ISourceRange;
import org.eclipse.jdt.core.SourceRange;
import org.eclipse.jdt.core.dom.*;
import org.junit.jupiter.api.Test;

import de.regelsuche.ast.iteration.TableXorReduction.Axis;
import de.regelsuche.ast.iteration.TableXorReduction.Storage;
import de.regelsuche.sdk.optimization.NumericKind;
import de.regelsuche.sdk.optimization.OptimizationGoal;
import de.regelsuche.sdk.optimization.SafetyProfile;

class JavaSplitTableAccumulationTest {
    private static final MathCleanUpOptions OPTIONS = new MathCleanUpOptions(true, EnumSet.of(NumericKind.BYTE, NumericKind.INT),
            SafetyProfile.PRESERVE_JAVA, OptimizationGoal.LOWER_ESTIMATED_RUNTIME, 1_000_000, 20_000, false, 17, List.of());
    private static final String HEAD = """
            class Sample {
              void encode(byte[][] out, byte[][] data, byte[][] c, byte[][] t, int n, int m, int offset, int bytes) {
            """;
    private static final String OUTER = HEAD + """
                for (int o=0; o<m; o++) {
                  byte[] dest = out[o];
                  byte[] co = c[o];
                  {
                    final int first=0;
                    byte[] initial = data[first];
                    byte[] row = t[co[first] & 255];
                    for (int p=offset; p<offset+bytes; ++p) { dest[p] = row[initial[p] & 255]; }
                  }
                  for (int i=1; i<n; ++i) {
                    byte[] x = data[i];
                    byte[] row = t[co[i] & 255];
                    for (int q=offset; q<offset+bytes; ++q) { dest[q] ^= row[x[q] & 255]; }
                  }
                }
              }
            }
            """;
    private static final String SIBLINGS = HEAD + """
                {
                  final int first=0;
                  for (int r=offset; r<offset+bytes; r++) {
                    final byte a=data[first][r];
                    for (int j=0; j<m; j++) { out[j][r] = t[a & 255][c[j][first] & 255]; }
                  }
                }
                for (int k=1; k<n; k++) {
                  for (int q=offset; q<offset+bytes; q++) {
                    final byte b=data[k][q];
                    for (int o=0; o<m; o++) { out[o][q] ^= t[b & 255][c[o][k] & 255]; }
                  }
                }
              }
            }
            """;

    private static JavaValueSourceSummary.Work work() { return new JavaValueSourceSummary.Work(100_000, OPTIONS, () -> false); }

    private static List<JavaSplitTableAccumulation> find(CompilationUnit unit, int selection, List<? extends ISourceRange> protectedRanges) {
        var candidates = new JavaByteTableAccumulation.Candidates(OPTIONS);
        unit.accept(new ASTVisitor() {
            @Override public boolean visit(VariableDeclarationFragment decl) { candidates.consider(decl); return true; }
        });
        return candidates.findSplit(unit, "digest", selection, 1, protectedRanges, work());
    }

    @Test void distinctInitialAndAccumulatingBindingsRecoverTheSameCoordinates() {
        var unit = JavaArrayStoreTest.parse(OUTER);
        var found = find(unit, -1, List.of());
        assertEquals(1, found.size());
        var region = found.getFirst();
        var evidence = region.evidence();
        assertEquals(List.of(Axis.OUTPUT, Axis.INPUT, Axis.POSITION), evidence.loopOrder());
        assertEquals(Storage.FIRST_STORE_THEN_XOR, evidence.storage());
        assertFalse(evidence.transposedLookup());
        assertEquals(1, region.statements().size());
        assertEquals(4, region.arrays().size());
        assertEquals(2, evidence.accessSchedule().stream().filter(a -> a.kind() == JavaByteTableAccumulation.AccessKind.ARRAY_WRITE).count());
        assertEquals(1, evidence.accessSchedule().stream().filter(a -> a.kind() == JavaByteTableAccumulation.AccessKind.ARRAY_READ
                && a.arrayRole() == JavaByteTableAccumulation.ArrayRole.OUTPUT && a.element() == JavaByteTableAccumulation.Element.BYTE).count());
        assertEquals(evidence, JavaSplitTableAccumulation.at(unit, evidence, work()).orElseThrow().evidence());
        assertTrue(find(unit, 0, List.of()).isEmpty());
        assertTrue(find(unit, -1, List.of(new SourceRange(OUTER.indexOf("dest[q]"), 2))).isEmpty());
    }

    @Test void preservesTableOrientationInTwoAdjacentStatementsAndReplaysAtItsStart() {
        var unit = JavaArrayStoreTest.parse(SIBLINGS);
        var region = find(unit, -1, List.of()).getFirst();
        assertEquals(2, region.statements().size());
        assertTrue(region.transposed());
        assertEquals(List.of(Axis.INPUT, Axis.POSITION, Axis.OUTPUT), region.evidence().loopOrder());
        assertEquals(region.evidence(), JavaSplitTableAccumulation.at(unit, region.evidence(), work()).orElseThrow().evidence());
        var normal = SIBLINGS.replace("t[a & 255][c[j][first] & 255]", "t[c[j][first] & 255][a & 255]")
                .replace("t[b & 255][c[o][k] & 255]", "t[c[o][k] & 255][b & 255]");
        assertFalse(find(JavaArrayStoreTest.parse(normal), -1, List.of()).getFirst().transposed());
    }

    @Test void rejectsChangedBoundsCoordinatesOperationsPhasesAndExtraObservations() {
        for (var change : List.of(
                OUTER.replace("first=0", "first=1"),
                OUTER.replace("i=1", "i=0"),
                OUTER.replace("q=offset", "q=0"),
                OUTER.replace("q<offset+bytes", "q<bytes"),
                OUTER.replace("dest[p] =", "dest[p] ^="),
                OUTER.replace("dest[q] ^=", "dest[q] ="),
                OUTER.replace("data[first]", "out[first]"),
                OUTER.replace("initial[p]", "initial[first]"),
                OUTER.replace("byte[] initial", "System.nanoTime(); byte[] initial"),
                OUTER.replace("byte[] initial", "byte[] extra=data[100]; byte[] initial"),
                SIBLINGS.replace("t[a & 255][c[j][first] & 255]", "t[c[j][first] & 255][a & 255]"),
                SIBLINGS.replace("for (int k=1;", "System.nanoTime(); for (int k=1;"))) {
            var bad = JavaArrayStoreTest.parse(change);
            assertTrue(find(bad, -1, List.of()).isEmpty(), change);
        }
    }
}
