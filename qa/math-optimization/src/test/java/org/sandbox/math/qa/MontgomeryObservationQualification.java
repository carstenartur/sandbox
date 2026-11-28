/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.math.qa;

import static org.junit.jupiter.api.Assertions.*;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.tools.ToolProvider;

/** Independent raw-limb oracle, with coverage collected only on a separately compiled instrumented copy. */
final class MontgomeryObservationQualification {
    private static final String OWNER = "org.bouncycastle.crypto.bls.BLS12_381G2HashToCurve";

    private MontgomeryObservationQualification() {}

    static long[] verify(Path output, String generated, String prefix) throws Exception {
        Path overlay = Files.createDirectories(output.resolve("instrumented"));
        String instrumented = generated;
        for (int i = 0; i < 2; i++) {
            String branch = prefix + (i == 0 ? "Left" : "Right") + "Value";
            String guard = "if (state.other == null) return " + branch + "(value,";
            assertEquals(instrumented.indexOf(guard), instrumented.lastIndexOf(guard));
            assertTrue(instrumented.contains(guard));
            instrumented = instrumented.replace(guard, "coverage[" + i + "]++;\n        " + guard);
        }
        String agreed = "if (java.util.Arrays.equals(a.v, b.v)) return a;";
        assertTrue(instrumented.contains(agreed));
        instrumented = instrumented.replace(agreed,
                "if (java.util.Arrays.equals(a.v, b.v)) { coverage[2]++; if (!java.util.Arrays.equals(value.v, state.alternateY.v)) coverage[3]++; return a; }");
        String single = "if (" + prefix + "Pair.length == 3) return isSquare;";
        assertTrue(instrumented.contains(single));
        instrumented = instrumented.replace(single, "if (" + prefix + "Pair.length == 3) { coverage[4]++; return isSquare; }");
        int end = instrumented.lastIndexOf('}');
        Path copy = Files.writeString(overlay.resolve("BLS12_381G2HashToCurve.java"), instrumented.substring(0,end)
                + " public static final long[] coverage = new long[5];\n" + instrumented.substring(end));
        Path applied = output.resolve("generated/classes"), original = output.resolve("original/classes");
        var compiler = ToolProvider.getSystemJavaCompiler();
        assertEquals(0, compiler.run(null,null,null,"--release","17","-proc:none","-sourcepath","","-cp",applied.toString(),
                "-d",overlay.toString(),copy.toString()));
        Path oracle = Files.createDirectories(output.resolve("observation-oracle"));
        Path source = Files.writeString(oracle.resolve("RawObservation.java"), PROBE);
        assertEquals(0,compiler.run(null,null,null,"--release","17","-proc:none","-Xlint:all","-Werror","-sourcepath","",
                "-cp",original.toString(),"-d",oracle.toString(),source.toString()));
        try (var first = loader(oracle,original); var second = loader(oracle,applied); var instrument = loader(oracle,overlay,applied)) {
            var expected = sample(first);
            assertEquals(expected, sample(second));
            assertEquals(expected, sample(instrument));
            long[] counts = ((long[])instrument.loadClass(OWNER).getField("coverage").get(null)).clone();
            assertEquals(64,counts[0]+counts[1]);
            assertTrue(counts[0]>0 && counts[1]>0 && counts[3]>0);
            assertTrue(counts[4] > 0);
            assertEquals(counts[2],counts[3]);
            assertEquals(64,counts[2] + counts[4]);
            return counts;
        }
    }

    private static URLClassLoader loader(Path... paths) throws Exception {
        URL[] urls = new URL[paths.length];
        for (int i = 0; i < paths.length; i++) urls[i] = paths[i].toUri().toURL();
        return new URLClassLoader(urls,ClassLoader.getPlatformClassLoader());
    }

    private static Object sample(ClassLoader loader) throws Exception {
        return loader.loadClass("org.bouncycastle.crypto.bls.RawObservation").getMethod("run").invoke(null);
    }

    private static final String PROBE = """
            package org.bouncycastle.crypto.bls;
            import java.math.BigInteger;
            import java.nio.charset.StandardCharsets;
            import java.util.ArrayList;
            import java.util.Arrays;
            import java.util.List;
            import java.util.Random;
            public final class RawObservation {
                public static List<String> run() {
                    var hash = new BLS12_381G2HashToCurve("QUUX-V01-CS02-with-BLS12381G2_XMD:SHA-256_SSWU_RO_".getBytes(StandardCharsets.US_ASCII));
                    var values = new ArrayList<String>();
                    var random = new Random(9380381L);
                    for (int i = 0; i < 32; i++) {
                        if (i >= 3) { new BigInteger(381,random); new BigInteger(381,random); }
                        byte[] message = new byte[32];
                        random.nextBytes(message);
                        var point = hash.hashToCurve(message);
                        values.add(Boolean.toString(point.isInfinity()));
                        values.add(Arrays.toString(point.x().v));
                        values.add(Arrays.toString(point.y().v));
                    }
                    return values;
                }
            }
            """;
}
