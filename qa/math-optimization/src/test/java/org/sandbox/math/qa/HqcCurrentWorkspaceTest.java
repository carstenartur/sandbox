/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.math.qa;

import static org.junit.jupiter.api.Assertions.*;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.math.BigInteger;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import javax.tools.ToolProvider;
import org.eclipse.jgit.api.Git;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;
import org.sandbox.jdt.internal.corext.fix.math.JavaScratchWorkspace;
import org.sandbox.jdt.triggerpattern.test.policy.PinnedGitRepository;
import de.regelsuche.sdk.optimization.OptimizationBudget;

/** Pinned current-source qualification; a verified local mirror avoids another network transfer. */
@EnabledIfSystemProperty(named = "sandbox.math.bc.current.checkout", matches = ".+")
class HqcCurrentWorkspaceTest {
    private static final String COMMIT = "156bb51e412b7a2d087282b0fd53c2122a2653ef";
    private static final String REMOTE = "https://github.com/bcgit/bc-java.git";
    private static final String UNIT = "org/bouncycastle/pqc/crypto/hqc/GF2x.java";
    private static final OptimizationBudget BUDGET = new OptimizationBudget(500_000, 20_000, 32, 30_000);
    @TempDir Path temporary;

    @Test void transformsThePinnedSourceAndChecksAllHqcSizesAgainstIndependentPolynomialMultiplication() throws Exception {
        Path mirror = Path.of(System.getProperty("sandbox.math.bc.current.checkout"));
        try (var git = Git.open(mirror.toFile())) {
            assertEquals(REMOTE, git.getRepository().getConfig().getString("remote", "origin", "url"));
            assertEquals(COMMIT, git.getRepository().resolve("refs/heads/main").name());
        }
        Path export = Path.of(System.getProperty("sandbox.math.hqc.output", "qa/math-optimization/target/hqc-workspace"));
        Files.createDirectories(export);
        try (var checkout = PinnedGitRepository.cloneAtCompact(temporary.resolve("upstream"), mirror.toUri(), "refs/heads/main", COMMIT);
                var git = Git.open(checkout.directory().toFile())) {
            assertEquals(COMMIT, checkout.headCommit());
            Path sourceRoot = checkout.directory().resolve("core/src/main/java");
            var original = Map.of(UNIT, Files.readString(sourceRoot.resolve(UNIT)));
            String originalSourceHash = CorpusFiles.sha256(sourceRoot.resolve(UNIT));
            Path baseline = export.resolve("baseline"), optimized = export.resolve("optimized");
            Files.createDirectories(baseline); Files.createDirectories(optimized);
            compileClosure(sourceRoot, baseline);
            var result = JavaScratchWorkspace.analyze(original, UNIT, List.of(baseline.toString()), 8, BUDGET, null);
            var candidate = result.candidate().orElseThrow(() -> new AssertionError(result.reason()));
            assertEquals(List.of(), candidate.initialization().plan().resetCells());
            var plan = candidate.verify(original, UNIT, List.of(baseline.toString()), 8, null);
            var changed = plan.apply(original);
            assertEquals(original, plan.undo(changed));
            compileSingle(original.get(UNIT), baseline, baseline);
            compileSingle(changed.get(UNIT), baseline, optimized);
            Files.writeString(export.resolve("GF2x.java"), changed.get(UNIT));
            try (var before = loader(baseline, baseline); var after = loader(optimized, baseline)) {
                var old = new Kernel(before); var next = new Kernel(after);
                var random = new Random(0x484351);
                for (int bits : new int[] {1, 63, 65, 703, 705, 767, 769, 17669, 35851, 57637}) {
                    int size = (bits + 63) >>> 6;
                    for (int trial = 0; trial < 3; trial++) {
                        long[] x = new long[size], y = new long[size];
                        for (int i = 0; i < size; i++) { x[i] = random.nextLong(); y[i] = random.nextLong(); }
                        x[size - 1] &= -1L >>> (64 - (bits & 63));
                        y[size - 1] &= -1L >>> (64 - (bits & 63));
                        BigInteger expected = multiply(x, y, bits);
                        assertEquals(expected, integer(old.multiply(bits, x, y, trial)));
                        assertEquals(expected, integer(next.multiply(bits, x, y, trial)));
                    }
                }
                for (int strength : new int[] {128, 192, 256}) {
                    Object oldHarness = before.loadClass("org.sandbox.math.qa.HqcWorkspaceHarness").getConstructor(int.class).newInstance(strength);
                    Object newHarness = after.loadClass("org.sandbox.math.qa.HqcWorkspaceHarness").getConstructor(int.class).newInstance(strength);
                    for (String operation : List.of("encapsulate", "decapsulate", "reject")) {
                        byte[] a = (byte[]) oldHarness.getClass().getMethod(operation).invoke(oldHarness);
                        byte[] b = (byte[]) newHarness.getClass().getMethod(operation).invoke(newHarness);
                        assertArrayEquals(a, b, strength + ":" + operation);
                    }
                }
            }
            Path patch = Path.of("qa/math-optimization/fixtures/current-hqc-workspace/workspace.patch.gz");
            try (var input = new java.util.zip.GZIPInputStream(Files.newInputStream(patch))) { git.apply().setPatch(input).call(); }
            assertEquals(changed.get(UNIT), Files.readString(sourceRoot.resolve(UNIT)), "The upstream patch must preserve ordinary Apply output");
            Path junit = Path.of(junit.framework.TestCase.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            Path test = checkout.directory().resolve("core/src/test/java/org/bouncycastle/pqc/crypto/hqc/GF2xWorkspaceTest.java");
            assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null, "--release", "8", "-Xlint:all,-options", "-Werror",
                "-cp", optimized + java.io.File.pathSeparator + baseline + java.io.File.pathSeparator + junit,
                "-d", optimized.toString(), test.toString()));
            try (var tests = new URLClassLoader(new java.net.URL[]{optimized.toUri().toURL(), baseline.toUri().toURL(), junit.toUri().toURL()},
                    ClassLoader.getPlatformClassLoader())) {
                var suiteType = tests.loadClass("junit.framework.TestSuite"); var resultType = tests.loadClass("junit.framework.TestResult");
                Object suite = suiteType.getConstructor(Class.class).newInstance(tests.loadClass("org.bouncycastle.pqc.crypto.hqc.GF2xWorkspaceTest"));
                Object resultOfTests = resultType.getConstructor().newInstance(); suiteType.getMethod("run", resultType).invoke(suite, resultOfTests);
                assertEquals(0, resultType.getMethod("errorCount").invoke(resultOfTests));
                assertEquals(0, resultType.getMethod("failureCount").invoke(resultOfTests));
                assertEquals(2, resultType.getMethod("runCount").invoke(resultOfTests));
            }
            Files.writeString(export.resolve("receipt.txt"), "remote=" + REMOTE + "\ncommit=" + COMMIT
                + "\nsource=" + originalSourceHash + "\ngenerated=" + CorpusFiles.sha256(sourceRoot.resolve(UNIT)) + "\nwork=" + result.work()
                + "\nresetCells=" + candidate.initialization().plan().resetCells() + "\npatch.sha256=" + CorpusFiles.sha256(patch)
                + "\nupstreamCandidateTests=2\n");
        }
    }

    private static void compileClosure(Path sources, Path output) {
        var files = new ArrayList<>(List.of("--release", "8", "-Xlint:-options", "-d", output.toString(), "-sourcepath", sources.toString()));
        for (String type : List.of("GF2x", "HQCKEMGenerator", "HQCKEMExtractor", "HQCKeyPairGenerator"))
            files.add(sources.resolve("org/bouncycastle/pqc/crypto/hqc/" + type + ".java").toString());
        assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null, files.toArray(String[]::new)));
    }

    private void compileSingle(String source, Path classpath, Path output) throws Exception {
        Path file = temporary.resolve("generated").resolve(UNIT);
        Files.createDirectories(file.getParent()); Files.writeString(file, source);
        assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null, "--release", "8", "-Xlint:all,-options", "-Werror",
            "-cp", classpath.toString(), "-d", output.toString(), file.toString()));
    }

    private static URLClassLoader loader(Path first, Path baseline) throws Exception {
        return new URLClassLoader(new java.net.URL[] {first.toUri().toURL(), baseline.toUri().toURL(),
            HqcWorkspaceHarness.class.getProtectionDomain().getCodeSource().getLocation()}, ClassLoader.getPlatformClassLoader());
    }

    private static final class Kernel {
        private final Constructor<?> constructor;
        private final Method multiplication;
        Kernel(ClassLoader loader) throws Exception {
            Class<?> type = loader.loadClass("org.bouncycastle.pqc.crypto.hqc.GF2x");
            constructor = type.getDeclaredConstructor(int.class); constructor.setAccessible(true);
            multiplication = type.getDeclaredMethod("mul", long[].class, long[].class, long[].class); multiplication.setAccessible(true);
        }
        long[] multiply(int bits, long[] left, long[] right, int alias) throws Exception {
            long[] x = left.clone(), y = right.clone(), output = alias == 1 ? x : alias == 2 ? y : new long[left.length];
            multiplication.invoke(constructor.newInstance(bits), x, y, output);
            return output;
        }
    }

    private static BigInteger multiply(long[] x, long[] y, int bits) {
        BigInteger a = integer(x), product = BigInteger.ZERO;
        for (int word = 0; word < y.length; word++) for (int bit = 0; bit < 64; bit++)
            if ((y[word] & (1L << bit)) != 0) product = product.xor(a.shiftLeft(word * 64 + bit));
        return product.xor(product.shiftRight(bits)).and(BigInteger.ONE.shiftLeft(bits).subtract(BigInteger.ONE));
    }

    private static BigInteger integer(long[] words) {
        byte[] bytes = new byte[words.length * 8];
        for (int word = 0; word < words.length; word++) for (int offset = 0; offset < 8; offset++)
            bytes[bytes.length - 1 - word * 8 - offset] = (byte) (words[word] >>> (offset * 8));
        return new BigInteger(1, bytes);
    }
}
