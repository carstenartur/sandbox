/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.math.qa;

import static org.junit.jupiter.api.Assertions.*;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.zip.GZIPInputStream;
import javax.tools.ToolProvider;
import org.eclipse.jdt.core.JavaCore;
import org.eclipse.jdt.core.dom.AST;
import org.eclipse.jdt.core.dom.ASTMatcher;
import org.eclipse.jdt.core.dom.ASTParser;
import org.eclipse.jdt.core.dom.CompilationUnit;
import org.eclipse.jgit.api.Git;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;
import org.sandbox.jdt.triggerpattern.test.policy.PinnedGitRepository;

/** Ordinary Apply on the current upstream source, followed by the reviewable upstream patch. */
@EnabledIfSystemProperty(named = "sandbox.math.bc.current.checkout", matches = ".+")
class BouncyCastleCurrentSwuTest {
    private static final String COMMIT = "156bb51e412b7a2d087282b0fd53c2122a2653ef";
    private static final String REMOTE = "https://github.com/bcgit/bc-java.git";
    private static final String UNIT = "org/bouncycastle/crypto/hash2curve/impl/SimplifiedShallueVanDeWoestijneMapToCurve.java";
    private static final Path FIXTURE = Path.of("qa/math-optimization/fixtures/current-swu/swu.patch.gz");
    @TempDir Path temporary;

    @Test void ordinaryApplyAndReviewedPatchHaveTheSameAstAndPassCurrentRfcAndSubclassTests() throws Exception {
        Path mirror = Path.of(System.getProperty("sandbox.math.bc.current.checkout"));
        Path binary = Path.of(System.getProperty("sandbox.math.current.binary"));
        try (var git = Git.open(mirror.toFile())) {
            assertEquals(REMOTE, git.getRepository().getConfig().getString("remote", "origin", "url"));
            assertEquals(COMMIT, git.getRepository().resolve("refs/heads/main").name());
        }
        try (var checkout = PinnedGitRepository.cloneAtCommitCompact(temporary.resolve("upstream"), mirror.toUri(), "refs/heads/main", COMMIT);
                var git = Git.open(checkout.directory().toFile())) {
            assertEquals(COMMIT, checkout.headCommit());
            Path tree = checkout.directory(), source = tree.resolve("core/src/main/java").resolve(UNIT);
            Path archive = temporary.resolve("source.jar");
            try (var jar = new JarOutputStream(Files.newOutputStream(archive))) {
                var entry = new JarEntry(UNIT); entry.setTime(0L); jar.putNextEntry(entry);
                Files.copy(source, jar); jar.closeEntry();
            }
            Path output = Path.of(System.getProperty("sandbox.math.swu.output",
                    temporary.resolve("qualification").toString()));
            ProjectMathScan.main(new String[] {binary.toString(), archive.toString(),
                    "qa/math-optimization/profiles/bc-mathematical.properties", output.toString(), CorpusFiles.sha256(archive), "17", UNIT});
            var report = new com.fasterxml.jackson.databind.ObjectMapper().readTree(output.resolve("review.json").toFile());
            assertEquals(4, report.path("acceptedRegions").asInt());
            String generated = Files.readString(output.resolve("generated").resolve(UNIT));
            try (var patch = new GZIPInputStream(Files.newInputStream(FIXTURE))) { git.apply().setPatch(patch).call(); }
            assertTrue(ast(generated).subtreeMatch(new ASTMatcher(true), ast(Files.readString(source))),
                    "The review patch may change comments/formatting only relative to ordinary Apply");
            Path classes = output.resolve("review-classes"); Files.createDirectories(classes);
            Path junit = Path.of(junit.framework.TestCase.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            String testPackage = "org.bouncycastle.crypto.hash2curve.test.";
            var tests = List.of(testPackage + "SimplifiedShallueVanDeWoestijneSquareTest", testPackage + "HashToEllipticCurveTest",
                    testPackage + "BLS12_381G1HashToCurveTest", testPackage + "H2cUtilsTest",
                    testPackage + "impl.SimplifiedShallueVanDeWoestijneMapToCurveTest");
            var args = new ArrayList<>(List.of("--release", "8", "-Xlint:all,-options", "-Werror", "-proc:none",
                    "-cp", binary + java.io.File.pathSeparator + junit, "-sourcepath", tree.resolve("core/src/test/java").toString(),
                    "-d", classes.toString(), source.toString()));
            for (String name : tests) args.add(tree.resolve("core/src/test/java").resolve(name.replace('.', '/') + ".java").toString());
            assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null, args.toArray(String[]::new)));
            int count = 0;
            try (var loader = new URLClassLoader(new java.net.URL[]{classes.toUri().toURL(), binary.toUri().toURL(), junit.toUri().toURL()},
                    ClassLoader.getPlatformClassLoader())) {
                var suiteType = loader.loadClass("junit.framework.TestSuite"); var resultType = loader.loadClass("junit.framework.TestResult");
                for (String name : tests) {
                    Object suite = suiteType.getConstructor(Class.class).newInstance(loader.loadClass(name));
                    Object result = resultType.getConstructor().newInstance(); suiteType.getMethod("run", resultType).invoke(suite, result);
                    assertEquals(0, resultType.getMethod("errorCount").invoke(result), name);
                    assertEquals(0, resultType.getMethod("failureCount").invoke(result), name);
                    count += (Integer) resultType.getMethod("runCount").invoke(result);
                }
            }
            assertEquals(8, count);
            Files.writeString(output.resolve("review-receipt.properties"), "upstream=" + COMMIT + "\nbinary.sha256=" + CorpusFiles.sha256(binary)
                    + "\npatch.sha256=" + CorpusFiles.sha256(FIXTURE) + "\ngenerated.sha256=" + CorpusFiles.sha256(output.resolve("generated").resolve(UNIT))
                    + "\nreview.source.sha256=" + CorpusFiles.sha256(source) + "\nreview.tests=" + count + "\n");
        }
    }

    private static CompilationUnit ast(String source) {
        var parser = ASTParser.newParser(AST.getJLSLatest());
        parser.setSource(source.toCharArray()); parser.setKind(ASTParser.K_COMPILATION_UNIT);
        var options = new java.util.HashMap<String, String>(); JavaCore.setComplianceOptions("17", options); parser.setCompilerOptions(options);
        var unit = (CompilationUnit) parser.createAST(null);
        for (var problem : unit.getProblems()) assertFalse(problem.isError(), problem.getMessage());
        return unit;
    }
}
