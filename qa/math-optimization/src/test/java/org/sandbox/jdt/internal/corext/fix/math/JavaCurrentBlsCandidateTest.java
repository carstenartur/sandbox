/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.internal.corext.fix.math;

import static org.junit.jupiter.api.Assertions.*;
import java.net.URI;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.tools.ToolProvider;
import org.eclipse.jgit.api.Git;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;
import org.sandbox.jdt.triggerpattern.test.policy.PinnedGitRepository;

/** Manual performance candidates, deliberately separate from source-certified cleanup eligibility. */
@EnabledIfSystemProperty(named = "sandbox.math.current.binary", matches = ".+")
class JavaCurrentBlsCandidateTest {
    private static final String COMMIT = "156bb51e412b7a2d087282b0fd53c2122a2653ef";
    private static final String BLS = "org/bouncycastle/crypto/bls/";
    private static final String HASH_TEST = "org/bouncycastle/crypto/hash2curve/test/";
    private static final Path FIXTURES = Path.of("qa/math-optimization/fixtures/current-bls");
    @TempDir Path temporary;

    @Test void buildsAllManualCandidatesAndQualifiesTheSelectedCombination() throws Exception {
        URI remote = URI.create(System.getProperty("sandbox.math.current.remote", "https://github.com/bcgit/bc-java.git"));
        Path binary = Path.of(System.getProperty("sandbox.math.current.binary"));
        Path junit = Path.of(junit.framework.TestCase.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        Path output = Path.of(System.getProperty("sandbox.math.current.candidates", "qa/math-optimization/target/current-bls-candidates"));
        try (var fixture = PinnedGitRepository.cloneAtCommitCompact(temporary.resolve("upstream"), remote, "refs/heads/main", COMMIT);
                var git = Git.open(fixture.directory().toFile())) {
            assertEquals(COMMIT, fixture.headCommit());
            var receipts = new StringBuilder("upstream=" + COMMIT + "\nbinary.sha256=" + digest(binary) + "\n");
            Path tree = fixture.directory();
            patch(git, "window", receipts);
            qualify(tree, binary, junit, output, "window", List.of("Fp2Element"),
                    List.of(BLS + "Fp2PublicPowerTest", HASH_TEST + "BLS12_381SerializationTest"), 27, receipts);
            patch(git, "denominator", receipts);
            qualify(tree, binary, junit, output, "denominator", List.of("BLS12_381G2HashToCurve"),
                    List.of(BLS + "BLSCommonDenominatorTest", BLS + "BLS12_381G2HashToCurveTest"), 12, receipts);
            patch(git, "norm", receipts);
            qualify(tree, binary, junit, output, "norm", List.of("BLS12_381G2HashToCurve", "BLS12_381Serialization"),
                    List.of(BLS + "BLSNormRootTest", HASH_TEST + "BLS12_381SerializationTest", HASH_TEST + "BLSSignerTest"), 41, receipts);
            qualify(tree, binary, junit, output, "selected", List.of("Fp2Element", "BLS12_381G2HashToCurve", "BLS12_381Serialization"),
                    List.of(BLS + "Fp2PublicPowerTest", BLS + "BLSCommonDenominatorTest", BLS + "BLSNormRootTest",
                            BLS + "BLS12_381G2HashToCurveTest", HASH_TEST + "BLS12_381SerializationTest", HASH_TEST + "BLSSignerTest"), 54, receipts);
            patch(git, "selected-tests", receipts);
            patch(git, "projective", receipts);
            patch(git, "projective-tests", receipts);
            qualify(tree, binary, junit, output, "projective", List.of("BLS12_381G2HashToCurve", "BLS12_381G2Point", "BLS12_381SubgroupCheck"),
                    List.of(BLS + "BLSProjectiveCarryTest", BLS + "BLS12_381G2HashToCurveTest"), 12, receipts);
            Path bridges = output.resolve("bridges"); Files.createDirectories(bridges);
            assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null, "--release", "8", "-Xlint:all,-options", "-Werror",
                    "-proc:none", "-cp", binary.toString(), "-d", bridges.toString(), FIXTURES.resolve("CurrentBlsCalls.java").toString()));
            try (var loader = new URLClassLoader(new java.net.URL[]{bridges.toUri().toURL(), binary.toUri().toURL()}, ClassLoader.getPlatformClassLoader())) {
                loader.loadClass("CurrentBlsCalls").getMethod("main", String[].class)
                        .invoke(null, (Object)new String[]{output.resolve("inputs").toAbsolutePath().toString()});
            }
            receipts.append("automatic.eligibility=not-proved\nprojective.selection=rejected-allocation-regression\n");
            Files.writeString(output.resolve("receipt.properties"), receipts);
        }
    }

    private static void patch(Git git, String name, StringBuilder receipts) throws Exception {
        Path path = FIXTURES.resolve(name + ".patch.gz");
        try (var input = new java.util.zip.GZIPInputStream(Files.newInputStream(path))) { git.apply().setPatch(input).call(); }
        receipts.append("patch.").append(name).append(".sha256=").append(digest(path)).append('\n');
    }

    private static void qualify(Path tree, Path binary, Path junit, Path output, String variant,
            List<String> production, List<String> tests, int expectedTests, StringBuilder receipts) throws Exception {
        Path directory = output.resolve(variant), classes = directory.resolve("classes"); Files.createDirectories(classes);
        var sourcePaths = new ArrayList<Path>();
        for (String name : production) {
            String relative = BLS + name + ".java";
            Path destination = directory.resolve("src").resolve(relative); Files.createDirectories(destination.getParent());
            Files.copy(tree.resolve("core/src/main/java").resolve(relative), destination, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            sourcePaths.add(destination);
            receipts.append(variant).append(".source.").append(name).append(".sha256=").append(digest(destination)).append('\n');
        }
        compile(sourcePaths, classes, binary, junit, false);
        var testPaths = tests.stream().map(name -> tree.resolve("core/src/test/java").resolve(name + ".java")).toList();
        // Existing serialization tests deliberately exercise deprecated public convenience methods.
        compile(testPaths, classes, binary, junit, true);
        try (var loader = new URLClassLoader(new java.net.URL[]{classes.toUri().toURL(), binary.toUri().toURL(), junit.toUri().toURL()},
                ClassLoader.getPlatformClassLoader())) {
            Class<?> suiteType = loader.loadClass("junit.framework.TestSuite"), resultType = loader.loadClass("junit.framework.TestResult");
            int count = 0;
            for (String name : tests) {
                Object suite = suiteType.getConstructor(Class.class).newInstance(loader.loadClass(name.replace('/', '.')));
                Object result = resultType.getConstructor().newInstance(); suiteType.getMethod("run", resultType).invoke(suite, result);
                assertEquals(0, resultType.getMethod("errorCount").invoke(result), variant + ": " + name);
                assertEquals(0, resultType.getMethod("failureCount").invoke(result), variant + ": " + name);
                count += (Integer)resultType.getMethod("runCount").invoke(result);
            }
            assertEquals(expectedTests, count, variant); receipts.append(variant).append(".tests=").append(count).append('\n');
        }
        try (var files = Files.walk(classes)) {
            for (Path file : files.filter(Files::isRegularFile).filter(path -> path.toString().endsWith(".class")).sorted().toList())
                receipts.append(variant).append(".class.").append(classes.relativize(file)).append(".sha256=").append(digest(file)).append('\n');
        }
    }

    private static void compile(List<Path> sources, Path classes, Path binary, Path junit, boolean legacyTests) {
        var args = new ArrayList<>(List.of("--release", "8", legacyTests ? "-Xlint:all,-options,-deprecation" : "-Xlint:all,-options",
                "-Werror", "-proc:none", "-cp", classes + java.io.File.pathSeparator + binary + java.io.File.pathSeparator + junit,
                "-d", classes.toString()));
        sources.forEach(path -> args.add(path.toString()));
        assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null, args.toArray(String[]::new)));
    }
    private static String digest(Path file) throws Exception {
        return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file)));
    }
}
