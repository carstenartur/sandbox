/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.math.qa;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import de.regelsuche.ast.iteration.TableXorReduction.Axis;
import de.regelsuche.ast.iteration.TableXorReduction.Storage;
import de.regelsuche.sdk.optimization.iteration.TableXorReductionSdk;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import org.eclipse.jdt.core.dom.AST;
import org.eclipse.jdt.core.dom.ASTParser;
import org.eclipse.jdt.core.dom.ASTVisitor;
import org.eclipse.jdt.core.dom.Block;
import org.eclipse.jdt.core.dom.ExpressionStatement;
import org.eclipse.jdt.core.dom.IfStatement;
import org.eclipse.jdt.core.dom.MethodDeclaration;
import org.eclipse.jdt.core.dom.MethodInvocation;
import org.eclipse.jdt.core.dom.Modifier;
import org.eclipse.jdt.core.dom.Statement;

/** Observe each registered implementation against its own compiled Apply result. */
final class ReedSolomonRegionSemantics {
    private static final int OFFSET = 3;
    private static final int COUNT = 13;

    private enum Shape { DISJOINT, EMPTY, REPEATED_OUTPUT, INPUT_OUTPUT, COEFFICIENT_OUTPUT, SHORT_INPUT, NULL_INPUT }

    private record Buffers(byte[][] matrix, byte[][] inputs, byte[][] outputs) {
        static Buffers create(Shape shape) {
            var random = new Random(503846);
            var buffers = new Buffers(new byte[2][22], new byte[4][22], new byte[2][22]);
            for (byte[][] rows : new byte[][][]{buffers.matrix, buffers.inputs, buffers.outputs}) {
                for (byte[] row : rows) random.nextBytes(row);
            }
            // Ensure a single known table mutation is observed once in the first output element.
            buffers.matrix[0][0] = 1;
            buffers.inputs[0][OFFSET] = 1;
            buffers.inputs[0][OFFSET + 1] = OFFSET;
            for (int i = 1; i < buffers.inputs.length; i++) buffers.matrix[0][i] = (byte) (200 + i);
            switch (shape) {
                case REPEATED_OUTPUT -> buffers.outputs[1] = buffers.outputs[0];
                case INPUT_OUTPUT -> buffers.outputs[0] = buffers.inputs[2];
                case COEFFICIENT_OUTPUT -> buffers.outputs[0] = buffers.matrix[1];
                case SHORT_INPUT -> buffers.inputs[3] = Arrays.copyOf(buffers.inputs[3], 7);
                case NULL_INPUT -> buffers.inputs[3] = null;
                default -> { }
            }
            return buffers;
        }

        static Buffers manyShortOutputs() {
            int rows = 4096;
            var buffers = new Buffers(new byte[rows][1], new byte[][]{{1}}, new byte[rows][1]);
            for (int row = 0; row < rows; row++) buffers.matrix[row][0] = (byte) row;
            return buffers;
        }

        void assertMatches(Buffers actual, String where) {
            assertTrue(Arrays.deepEquals(matrix, actual.matrix), where + " coefficient rows");
            assertTrue(Arrays.deepEquals(inputs, actual.inputs), where + " input rows");
            assertTrue(Arrays.deepEquals(outputs, actual.outputs), where + " output rows");
        }
    }

    static void compare(Object original, Object generated) throws ReflectiveOperationException {
        String loop = original.getClass().getName();
        assertEquals(loop, generated.getClass().getName());
        for (Shape shape : Shape.values()) {
            String where = loop + " " + shape;
            int count = shape == Shape.EMPTY ? 0 : COUNT;
            var before = Buffers.create(shape);
            var after = Buffers.create(shape);
            Class<?> expectedError = switch (shape) {
                case SHORT_INPUT -> ArrayIndexOutOfBoundsException.class;
                case NULL_INPUT -> NullPointerException.class;
                default -> null;
            };
            assertEquals(expectedError, invoke(original, before, count), where + " original exception");
            assertEquals(expectedError, invoke(generated, after, count), where + " Apply exception");
            before.assertMatches(after, where);
            if (shape == Shape.SHORT_INPUT) {
                assertFalse(Arrays.deepEquals(Buffers.create(shape).outputs, before.outputs),
                        where + " must exercise writes preceding an exception");
            }
            if (shape == Shape.DISJOINT || shape == Shape.EMPTY) {
                var independent = Buffers.create(shape);
                for (int o = 0; o < independent.outputs.length; o++) {
                    for (int pos = OFFSET; pos < OFFSET + count; pos++) {
                        int sum = 0;
                        for (int i = 0; i < independent.inputs.length; i++) {
                            sum ^= product(independent.matrix[o][i] & 255, independent.inputs[i][pos] & 255);
                        }
                        independent.outputs[o][pos] = (byte) sum;
                    }
                }
                independent.assertMatches(before, where + " polynomial oracle");
            }
        }
        // Some upstream orders initialize from input 0 before looping over the remaining inputs.
        for (int inputCount : new int[]{Integer.MIN_VALUE, 0, 1, 3, 5}) {
            var before = Buffers.create(Shape.DISJOINT);
            var after = Buffers.create(Shape.DISJOINT);
            String where = loop + " inputCount=" + inputCount;
            Class<?> expectedError = inputCount > before.inputs.length ? ArrayIndexOutOfBoundsException.class : null;
            assertEquals(expectedError, invoke(original, before, inputCount, COUNT), where);
            assertEquals(expectedError, invoke(generated, after, inputCount, COUNT), where);
            before.assertMatches(after, where);
        }
        compareTableRowAlias(original, generated);
    }

    /** Exercise signed bounds, incomplete buffers and mutable table rows against this original order. */
    static void checkInterchanged(Object original, Object generated) throws ReflectiveOperationException {
        record Window(int inputs, int outputs, int offset, int count) {}
        var cases = List.of(new Window(4, 2, -1, COUNT), new Window(4, 2, Integer.MAX_VALUE, 1),
                new Window(4, 2, OFFSET, Integer.MIN_VALUE), new Window(4, 2, OFFSET, 30),
                new Window(4, 3, OFFSET, COUNT), new Window(4, 3, OFFSET, 0),
                new Window(4, 0, OFFSET, COUNT), new Window(0, 2, OFFSET, COUNT),
                new Window(-1, 2, OFFSET, COUNT), new Window(Integer.MAX_VALUE, 2, OFFSET, COUNT));
        for (var test : cases) {
            var before = Buffers.create(Shape.DISJOINT);
            var after = Buffers.create(Shape.DISJOINT);
            assertEquals(invoke(original, before, test.inputs(), test.outputs(), test.offset(), test.count()),
                    invoke(generated, after, test.inputs(), test.outputs(), test.offset(), test.count()),
                    test.toString());
            before.assertMatches(after, test.toString());
        }
        for (var invalid : Malformation.values()) {
            for (int count : new int[]{0, COUNT}) {
                var before = malformed(invalid);
                var after = malformed(invalid);
                String where = "malformed buffer " + invalid + ", count=" + count;
                assertEquals(invoke(original, before, 4, 2, OFFSET, count),
                        invoke(generated, after, 4, 2, OFFSET, count), where);
                before.assertMatches(after, where);
            }
        }
        var manyOriginal = Buffers.manyShortOutputs();
        var manyGenerated = Buffers.manyShortOutputs();
        assertNull(invoke(original, manyOriginal, 1, manyOriginal.outputs.length, 0, 1));
        assertNull(invoke(generated, manyGenerated, 1, manyGenerated.outputs.length, 0, 1));
        manyOriginal.assertMatches(manyGenerated, "many one-byte outputs");
        assertEquals((byte) 1, manyGenerated.outputs[1][0]);

        byte[][] originalTable = multiplicationTable(original), generatedTable = multiplicationTable(generated);
        byte[] oldOriginal = originalTable[1], oldGenerated = generatedTable[1];
        try {
            for (boolean used : List.of(false, true)) {
                for (boolean missing : List.of(false, true)) {
                    var before = Buffers.create(Shape.DISJOINT);
                    var after = Buffers.create(Shape.DISJOINT);
                    for (var b : List.of(before, after)) {
                        for (byte[] row : b.matrix) Arrays.fill(row, (byte) 0);
                        if (used) b.matrix[1][0] = 1;
                    }
                    originalTable[1] = missing ? null : new byte[0];
                    generatedTable[1] = missing ? null : new byte[0];
                    String where = "table row used=" + used + ", null=" + missing;
                    Class<?> error = used ? (missing ? NullPointerException.class : ArrayIndexOutOfBoundsException.class) : null;
                    assertEquals(error, invoke(original, before, COUNT), where);
                    assertEquals(error, invoke(generated, after, COUNT), where);
                    before.assertMatches(after, where);
                    // A used bad row is reached after a visible first output write in both originals.
                    if (used) assertFalse(Arrays.deepEquals(Buffers.create(Shape.DISJOINT).outputs, before.outputs), where);
                }
            }
        } finally {
            originalTable[1] = oldOriginal;
            generatedTable[1] = oldGenerated;
        }
    }

    private enum Malformation { NULL_MATRIX, NULL_INPUTS, NULL_OUTPUTS, NULL_COEFFICIENT_ROW, SHORT_COEFFICIENT_ROW,
        NULL_OUTPUT_ROW, SHORT_OUTPUT_ROW }

    private static Buffers malformed(Malformation kind) {
        var b = Buffers.create(Shape.DISJOINT);
        return switch (kind) {
            case NULL_MATRIX -> new Buffers(null, b.inputs, b.outputs);
            case NULL_INPUTS -> new Buffers(b.matrix, null, b.outputs);
            case NULL_OUTPUTS -> new Buffers(b.matrix, b.inputs, null);
            case NULL_COEFFICIENT_ROW -> { b.matrix[1] = null; yield b; }
            case SHORT_COEFFICIENT_ROW -> { b.matrix[1] = new byte[1]; yield b; }
            case NULL_OUTPUT_ROW -> { b.outputs[1] = null; yield b; }
            case SHORT_OUTPUT_ROW -> { b.outputs[1] = new byte[OFFSET + 1]; yield b; }
        };
    }

    /** Probes use a separate class loader. The normal correctness and timing runs use the untouched Apply sources. */
    static void instrumentBranches(Path originals, Path generated, Set<String> changed, Path output) throws IOException {
        for (String name : changed) {
            var path = Path.of("com", "backblaze", "erasure", name + ".java");
            String source = Files.readString(generated.resolve(path)), original = Files.readString(originals.resolve(path));
            var parser = ASTParser.newParser(AST.getJLSLatest());
            parser.setSource(source.toCharArray());
            var branches = new ArrayList<IfStatement>();
            var helpers = new ArrayList<MethodDeclaration>();
            parser.createAST(null).accept(new ASTVisitor() {
                @Override public boolean visit(MethodDeclaration method) {
                    if (Modifier.isPrivate(method.getModifiers()) && Modifier.isStatic(method.getModifiers())) {
                        helpers.add(method);
                    }
                    return true;
                }
                @Override public boolean visit(IfStatement statement) {
                    if (statement.getThenStatement() instanceof Block && statement.getElseStatement() instanceof Block block
                            && !block.statements().isEmpty()) {
                        var first = (Statement) block.statements().get(0);
                        var last = (Statement) block.statements().get(block.statements().size() - 1);
                        String fallback = source.substring(first.getStartPosition(), last.getStartPosition() + last.getLength());
                        if (fallback.contains("for (") && original.contains(fallback)) branches.add(statement);
                    }
                    return true;
                }
            });
            assertEquals(1, branches.size(), name + " source-bound fallback");
            var branch = branches.get(0);
            var fast = ((Block) branch.getThenStatement()).statements();
            assertEquals(1, fast.size(), name + " fast branch must call the extracted kernel");
            var invocation = assertInstanceOf(MethodInvocation.class,
                    assertInstanceOf(ExpressionStatement.class, fast.get(0)).getExpression());
            var matches = helpers.stream().filter(method -> method.getName().getIdentifier()
                    .equals(invocation.getName().getIdentifier())
                    && method.parameters().size() == invocation.arguments().size()).toList();
            assertEquals(1, matches.size(), name + " uniquely identified private static kernel");
            int kernel = matches.get(0).getBody().getStartPosition() + 1;
            int fallback = branch.getElseStatement().getStartPosition() + 1;
            var probe = new StringBuilder(source);
            if (kernel > fallback) {
                probe.insert(kernel, marker("INTERCHANGED"));
                probe.insert(fallback, marker("FALLBACK"));
            } else {
                probe.insert(fallback, marker("FALLBACK"));
                probe.insert(kernel, marker("INTERCHANGED"));
            }
            Files.createDirectories(output.resolve(path).getParent());
            Files.writeString(output.resolve(path), probe);
        }
    }

    private static String marker(String branch) {
        return "if (java.lang.Thread.currentThread() != null) throw new java.lang.AssertionError(\"" + branch + "\");";
    }

    static void checkBranchSelection(Object loop) throws ReflectiveOperationException {
        int data = 17, parity = 3, size = 4096, offset = 7;
        var disjoint = new Buffers(new byte[parity][data], new byte[data][offset + size], new byte[parity][offset + size]);
        assertProbe(loop, disjoint, offset, size, "INTERCHANGED");
        assertProbe(loop, Buffers.manyShortOutputs(), 0, 1, "FALLBACK");
        disjoint.outputs[0] = disjoint.inputs[0];
        assertProbe(loop, disjoint, offset, size, "FALLBACK");
        disjoint.outputs[0] = new byte[offset + size];
        disjoint.inputs[data - 1] = null;
        assertProbe(loop, disjoint, offset, size, "FALLBACK");
    }

    private static void assertProbe(Object loop, Buffers buffers, int offset, int count, String branch)
            throws ReflectiveOperationException {
        var method = loop.getClass().getMethod("codeSomeShards", byte[][].class, byte[][].class, int.class,
                byte[][].class, int.class, int.class, int.class);
        try {
            method.invoke(loop, buffers.matrix, buffers.inputs, buffers.inputs.length, buffers.outputs,
                    buffers.outputs.length, offset, count);
            throw new AssertionError("No guard branch reached: " + loop.getClass().getName());
        } catch (InvocationTargetException error) {
            assertEquals(AssertionError.class, error.getCause().getClass());
            assertEquals(branch, error.getCause().getMessage(), loop.getClass().getName());
        }
    }

    private static void compareTableRowAlias(Object original, Object generated) throws ReflectiveOperationException {
        var originalTable = multiplicationTable(original);
        var generatedTable = multiplicationTable(generated);
        byte[] savedOriginal = originalTable[1].clone();
        byte[] savedGenerated = generatedTable[1].clone();
        try {
            var before = Buffers.create(Shape.DISJOINT);
            var after = Buffers.create(Shape.DISJOINT);
            before.outputs[0] = originalTable[1];
            after.outputs[0] = generatedTable[1];
            assertNull(invoke(original, before, COUNT));
            assertNull(invoke(generated, after, COUNT));
            before.assertMatches(after, original.getClass().getName() + " table/output alias");
        } finally {
            System.arraycopy(savedOriginal, 0, originalTable[1], 0, savedOriginal.length);
            System.arraycopy(savedGenerated, 0, generatedTable[1], 0, savedGenerated.length);
        }
    }

    record Reduction(List<Axis> order, Storage storage, boolean transposed) {}

    static Optional<Reduction> readReduction(JsonNode file, Path path) throws IOException {
        var regions = file.required("byteTableAccumulations");
        var expectedOrder = switch (path.getFileName().toString()) {
            case "ByteOutputInputTableCodingLoop.java" -> List.of(Axis.POSITION, Axis.OUTPUT, Axis.INPUT);
            case "OutputByteInputTableCodingLoop.java" -> List.of(Axis.OUTPUT, Axis.POSITION, Axis.INPUT);
            case "ByteInputOutputTableCodingLoop.java" -> List.of(Axis.POSITION, Axis.INPUT, Axis.OUTPUT);
            case "InputByteOutputTableCodingLoop.java" -> List.of(Axis.INPUT, Axis.POSITION, Axis.OUTPUT);
            case "InputOutputByteTableCodingLoop.java" -> List.of(Axis.INPUT, Axis.OUTPUT, Axis.POSITION);
            case "OutputInputByteTableCodingLoop.java" -> List.of(Axis.OUTPUT, Axis.INPUT, Axis.POSITION);
            default -> List.<Axis>of();
        };
        assertEquals(expectedOrder.isEmpty() ? 0 : 1, regions.size(), path.toString());
        if (expectedOrder.isEmpty()) return Optional.empty();
        var region = regions.get(0);
        var order = new ArrayList<Axis>();
        region.required("loopOrder").forEach(axis -> order.add(Axis.valueOf(axis.asText())));
        assertEquals(expectedOrder, order);
        var storage = Storage.valueOf(region.required("storage").asText());
        boolean scalar = order.getLast() == Axis.INPUT;
        assertEquals(scalar ? Storage.ZERO_XOR_REDUCE_THEN_STORE : Storage.FIRST_STORE_THEN_XOR, storage);
        boolean transposed = path.getFileName().toString().equals("InputByteOutputTableCodingLoop.java");
        assertEquals(transposed, region.required("transposedLookup").asBoolean());
        assertEquals("MAY_ALIAS", region.required("aliasing").asText());
        assertEquals("UNVERIFIED_TABLE", region.required("fieldClassification").asText());
        assertFalse(region.required("editAuthorized").asBoolean());
        assertEquals(CorpusFiles.sha256(path), region.required("sourceSha256").asText());
        var source = Files.readString(path);
        int start = region.required("sourceStart").asInt();
        int end = start + region.required("sourceLength").asInt();
        String body = source.substring(start, end);
        assertTrue(start > source.indexOf("void codeSomeShards"), path.toString());
        if (scalar) {
            assertTrue(body.contains("value ^=") && body.contains("= (byte) value"), path.toString());
            var loops = region.required("loops");
            assertEquals(3, loops.size());
            int parentStart = start, parentEnd = end;
            for (var loop : loops) {
                int loopStart = loop.required("sourceStart").asInt();
                int loopEnd = loopStart + loop.required("sourceLength").asInt();
                assertTrue(loopStart >= parentStart && loopEnd <= parentEnd && source.startsWith("for (", loopStart));
                parentStart = loopStart; parentEnd = loopEnd;
            }
        } else {
            assertTrue(body.contains("iInput = 0") && body.contains("iInput = 1")
                    && body.contains("] ^=") && body.contains("] ="), path.toString());
        }
        var roles = Set.of("OUTPUT", "COEFFICIENT", "INPUT", "TABLE");
        for (String role : roles) assertFalse(region.required("arrayBindings").required(role).asText().isBlank());
        var accesses = region.required("accessSchedule");
        if (scalar) assertEquals(8, accesses.size());
        var readRoles = new HashSet<String>();
        for (var access : accesses) {
            var role = access.required("arrayRole").asText();
            assertTrue(roles.contains(role));
            int accessStart = access.required("sourceStart").asInt();
            int accessLength = access.required("sourceLength").asInt();
            assertTrue(accessStart >= start && accessLength > 0 && accessStart + accessLength <= end);
            int depth = access.required("loopDepth").asInt();
            assertTrue(depth >= (scalar ? 1 : 0) && depth <= order.size());
            if ("ARRAY_READ".equals(access.required("kind").asText())) readRoles.add(role);
        }
        assertTrue(readRoles.containsAll(Set.of("COEFFICIENT", "INPUT", "TABLE")));
        int outputWrites = 0;
        for (var access : accesses) {
            if (access.required("kind").asText().equals("ARRAY_WRITE")) {
                assertEquals("BYTE", access.required("element").asText());
                assertEquals("OUTPUT", access.required("arrayRole").asText());
                outputWrites++;
            }
        }
        assertEquals(scalar ? 1 : 2, outputWrites);
        return Optional.of(new Reduction(List.copyOf(order), storage, transposed));
    }

    static void checkTypedReduction(Object original, Object generated, Reduction reduction)
            throws ReflectiveOperationException {
        var originalTable = multiplicationTable(original);
        var generatedTable = multiplicationTable(generated);
        for (var table : new byte[][][]{originalTable, generatedTable}) {
            var evidence = TableXorReductionSdk.verifyBinaryField(table).orElseThrow();
            assertEquals(0x11d, evidence.modulus());
            assertEquals(65_536, evidence.productsChecked());
        }
        var canonical = compareDisjointLookup(original, generated, reduction, originalTable);
        // Mutate a non-diagonal lookup used in the second byte. The mirror cell is a control:
        // only the address actually used by the original orientation may affect that byte.
        for (boolean mirror : List.of(false, true)) {
            int row = reduction.transposed() != mirror ? OFFSET : 1;
            int column = reduction.transposed() != mirror ? 1 : OFFSET;
            originalTable[row][column] ^= 1;
            generatedTable[row][column] ^= 1;
            try {
                assertTrue(TableXorReductionSdk.verifyBinaryField(originalTable).isEmpty());
                assertTrue(TableXorReductionSdk.verifyBinaryField(generatedTable).isEmpty());
                var mutated = compareDisjointLookup(original, generated, reduction, originalTable);
                assertEquals(mirror ? 0 : 1, canonical.outputs[0][OFFSET + 1] ^ mutated.outputs[0][OFFSET + 1]);
            } finally {
                originalTable[row][column] ^= 1;
                generatedTable[row][column] ^= 1;
            }
        }
    }

    private static Buffers compareDisjointLookup(Object original, Object generated, Reduction reduction,
            byte[][] table) throws ReflectiveOperationException {
        var expected = Buffers.create(Shape.DISJOINT);
        if (reduction.transposed()) {
            for (int o = 0; o < expected.outputs.length; o++) {
                for (int p = OFFSET; p < OFFSET + COUNT; p++) {
                    int value = 0;
                    for (int i = 0; i < expected.inputs.length; i++) {
                        value ^= table[expected.inputs[i][p] & 255][expected.matrix[o][i] & 255];
                    }
                    expected.outputs[o][p] = (byte) value;
                }
            }
        } else {
            var model = TableXorReductionSdk.describe(reduction.order(), reduction.storage());
            byte[][] window = TableXorReductionSdk.evaluate(model, table, expected.matrix, expected.inputs,
                    expected.inputs.length, expected.outputs.length, OFFSET, COUNT);
            assertEquals(expected.outputs.length, window.length);
            for (int o = 0; o < expected.outputs.length; o++) {
                assertEquals(COUNT, window[o].length);
                System.arraycopy(window[o], 0, expected.outputs[o], OFFSET, COUNT);
            }
        }
        for (Object loop : List.of(original, generated)) {
            var actual = Buffers.create(Shape.DISJOINT);
            assertNull(invoke(loop, actual, COUNT));
            expected.assertMatches(actual, loop.getClass().getName() + " table oracle");
        }
        return expected;
    }

    private static byte[][] multiplicationTable(Object loop) throws ReflectiveOperationException {
        return (byte[][]) loop.getClass().getClassLoader().loadClass("com.backblaze.erasure.Galois")
                .getField("MULTIPLICATION_TABLE").get(null);
    }

    /** Polynomial multiplication over GF(2) with reduction modulo x^8 + x^4 + x^3 + x^2 + 1. */
    private static int product(int left, int right) {
        int result = 0;
        while (right != 0) {
            if ((right & 1) != 0) result ^= left;
            right >>>= 1;
            left <<= 1;
            if ((left & 256) != 0) left ^= 0x11d;
        }
        return result;
    }

    private static Class<?> invoke(Object loop, Buffers buffers, int count) throws ReflectiveOperationException {
        return invoke(loop, buffers, buffers.inputs.length, count);
    }

    private static Class<?> invoke(Object loop, Buffers buffers, int inputCount, int count)
            throws ReflectiveOperationException {
        return invoke(loop, buffers, inputCount, buffers.outputs.length, OFFSET, count);
    }

    private static Class<?> invoke(Object loop, Buffers buffers, int inputCount, int outputCount, int offset, int count)
            throws ReflectiveOperationException {
        var method = loop.getClass().getMethod("codeSomeShards", byte[][].class, byte[][].class, int.class,
                byte[][].class, int.class, int.class, int.class);
        try {
            method.invoke(loop, buffers.matrix, buffers.inputs, inputCount, buffers.outputs, outputCount, offset, count);
            return null;
        } catch (InvocationTargetException failure) {
            return failure.getCause().getClass();
        }
    }

    private ReedSolomonRegionSemantics() { }
}
