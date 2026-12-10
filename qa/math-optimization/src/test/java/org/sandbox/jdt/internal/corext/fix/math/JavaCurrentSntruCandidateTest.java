/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.internal.corext.fix.math;

import static org.junit.jupiter.api.Assertions.*;
import java.net.URI;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import javax.tools.ToolProvider;
import org.eclipse.jgit.api.Git;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;
import org.sandbox.jdt.triggerpattern.test.policy.PinnedGitRepository;

/** Conditional experiment, including an executable counterexample to unconditional eligibility. */
@EnabledIfSystemProperty(named = "sandbox.math.current.binary", matches = ".+")
class JavaCurrentSntruCandidateTest {
    private static final String COMMIT = "156bb51e412b7a2d087282b0fd53c2122a2653ef";
    private static final Path FIXTURES = Path.of("qa/math-optimization/fixtures/current-sntru");
    @TempDir Path temporary;

    @Test void completeKemAllParametersAndPolicyBoundaries() throws Exception {
        URI remote = URI.create(System.getProperty("sandbox.math.current.remote", "https://github.com/bcgit/bc-java.git"));
        Path binary = Path.of(System.getProperty("sandbox.math.current.binary"));
        Path junit = Path.of(junit.framework.TestCase.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        Path output = Path.of(System.getProperty("sandbox.math.current.sntru", "qa/math-optimization/target/current-sntru-candidate"));
        Path classes = output.resolve("candidate/classes"), bridges = output.resolve("bridges");
        Files.createDirectories(classes); Files.createDirectories(bridges);
        var receipt = new StringBuilder("upstream=" + COMMIT + "\nbinary.sha256=" + digest(binary) + "\n");
        try (var fixture = PinnedGitRepository.cloneAtCommitCompact(temporary.resolve("upstream"), remote, "refs/heads/main", COMMIT);
                var git = Git.open(fixture.directory().toFile())) {
            assertEquals(COMMIT, fixture.headCommit()); Path patch = FIXTURES.resolve("private-streaming.patch.gz");
            try (var stream = new java.util.zip.GZIPInputStream(Files.newInputStream(patch))) { git.apply().setPatch(stream).call(); }
            receipt.append("patch.sha256=").append(digest(patch)).append('\n');
            var sourcePaths = new ArrayList<Path>();
            for (String name : List.of("Utils", "SNTRUPrimeKEMGenerator")) {
                String relative = "org/bouncycastle/pqc/crypto/ntruprime/" + name + ".java";
                Path source = fixture.directory().resolve("core/src/main/java").resolve(relative);
                Path copied = output.resolve("candidate/src").resolve(relative); Files.createDirectories(copied.getParent());
                Files.copy(source, copied, java.nio.file.StandardCopyOption.REPLACE_EXISTING); sourcePaths.add(copied);
                receipt.append("source.").append(name).append(".sha256=").append(digest(source)).append('\n');
            }
            // The upstream Utils file already has cast and compound-assignment lint findings.
            compile(sourcePaths, classes, binary.toString(), "-Xlint:all,-options,-cast,-lossy-conversions");
            var tests = List.of("org.bouncycastle.pqc.crypto.ntruprime.PrivateHashInputTest",
                    "org.bouncycastle.pqc.crypto.ntruprime.SNTRUPrivateInputKEMTest",
                    "org.bouncycastle.crypto.digests.SHA512StateDependencyTest");
            compile(tests.stream().map(name -> fixture.directory().resolve("core/src/test/java").resolve(name.replace('.', '/') + ".java")).toList(),
                    classes, classes + java.io.File.pathSeparator + binary + java.io.File.pathSeparator + junit, "-Xlint:all,-options");
            compile(List.of(FIXTURES.resolve("CurrentSntruCalls.java")), bridges, binary.toString(), "-Xlint:all,-options");
            try (var old = loader(null, bridges, binary, junit); var changed = loader(classes, bridges, binary, junit)) {
                Class<?> suiteType = changed.loadClass("junit.framework.TestSuite"), resultType = changed.loadClass("junit.framework.TestResult");
                int count = 0;
                for (String name : tests) {
                    Object suite = suiteType.getConstructor(Class.class).newInstance(changed.loadClass(name));
                    Object result = resultType.getConstructor().newInstance(); suiteType.getMethod("run", resultType).invoke(suite, result);
                    assertEquals(0, resultType.getMethod("failureCount").invoke(result), name);
                    assertEquals(0, resultType.getMethod("errorCount").invoke(result), name);
                    count += (Integer)resultType.getMethod("runCount").invoke(result);
                }
                assertEquals(6, count);
                Class<?> before = old.loadClass("CurrentSntruCalls"), after = changed.loadClass("CurrentSntruCalls");
                var original = before.getMethod("scenario", int.class, long.class, int.class, int.class);
                var candidate = after.getMethod("scenario", int.class, long.class, int.class, int.class);
                for (int parameter = 0; parameter < 6; parameter++) {
                    for (int seed = 0; seed < 2; seed++)
                        assertArrayEquals((byte[])original.invoke(null, parameter, (long)seed, 0, 0),
                                (byte[])candidate.invoke(null, parameter, (long)seed, 0, 0), "complete KEM " + parameter + ":" + seed);
                    for (int failure = 1; failure <= 5; failure++)
                        assertArrayEquals((byte[])original.invoke(null, parameter, 0L, failure, 0),
                                (byte[])candidate.invoke(null, parameter, 0L, failure, 0), "policy position " + failure);
                    assertArrayEquals((byte[])original.invoke(null, parameter, 0L, 0, 1),
                            (byte[])candidate.invoke(null, parameter, 0L, 0, 1), "borrowed public encoding " + parameter);
                    assertFalse(Arrays.equals((byte[])original.invoke(null, parameter, 0L, 0, 2),
                            (byte[])candidate.invoke(null, parameter, 0L, 0, 2)), "stack observation must reject general substitution");
                }
                before.getMethod("main", String[].class).invoke(null, (Object)new String[]{output.resolve("inputs").toAbsolutePath().toString()});
            }
            receipt.append("tests=6\nparameters=6\ncompleteKemCases=12\ntamperedCases=36\nthrowPositions=30\nborrowedEncodingCases=6\nframeCounterexamples=6\n")
                    .append("selection=rejected-unconditional-policy\nautomatic.eligibility=not-proved\n");
            try (var files = Files.walk(classes)) {
                for (Path file : files.filter(Files::isRegularFile).filter(path -> path.toString().endsWith(".class")).sorted().toList())
                    receipt.append("class.").append(classes.relativize(file)).append(".sha256=").append(digest(file)).append('\n');
            }
            Files.writeString(output.resolve("receipt.properties"), receipt);
        }
    }
    private static URLClassLoader loader(Path classes, Path bridges, Path binary, Path junit) throws Exception {
        var urls = new ArrayList<java.net.URL>(); if (classes != null) urls.add(classes.toUri().toURL());
        urls.add(bridges.toUri().toURL()); urls.add(binary.toUri().toURL()); urls.add(junit.toUri().toURL());
        return new URLClassLoader(urls.toArray(java.net.URL[]::new), ClassLoader.getPlatformClassLoader());
    }
    private static void compile(List<Path> sources, Path classes, String classpath, String lint) {
        var args = new ArrayList<>(List.of("--release", "8", lint, "-Werror", "-proc:none", "-cp", classpath, "-d", classes.toString()));
        sources.forEach(path -> args.add(path.toString()));
        assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null, args.toArray(String[]::new)));
    }
    private static String digest(Path file) throws Exception {
        return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file)));
    }
}
