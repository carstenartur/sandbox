package org.sandbox.math.qa;

import static org.junit.jupiter.api.Assertions.*;
import java.net.URI;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import javax.tools.ToolProvider;
import org.eclipse.jdt.core.JavaCore;
import org.eclipse.jdt.core.dom.AST;
import org.eclipse.jdt.core.dom.ASTParser;
import org.eclipse.jdt.core.dom.CompilationUnit;
import org.eclipse.jface.text.Document;
import org.eclipse.text.edits.TextEdit;
import org.eclipse.jgit.api.Git;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;
import org.sandbox.jdt.internal.corext.fix.math.MathCleanUpOptions;
import org.sandbox.jdt.internal.corext.fix.math.MathematicalAnalysis;
import org.sandbox.jdt.triggerpattern.test.policy.PinnedGitRepository;

/** Ordinary Analyze/Apply on the actual current polynomial implementation, followed by complete consumers. */
@EnabledIfSystemProperty(named = "sandbox.math.bc.byteField.current", matches = "true")
class BouncyCastleByteFieldCurrentTest {
    private static final String COMMIT = "156bb51e412b7a2d087282b0fd53c2122a2653ef";
    private static final String PACKAGE = "org/bouncycastle/crypto/threshold/";
    private static final String TARGET = PACKAGE + "Polynomial.java";
    private static final List<String> COHORT = List.of("SecretShare.java", "SecretSplitter.java", "ShamirSecretSplitter.java",
        "ShamirSplitSecret.java", "ShamirSplitSecretShare.java", "SplitSecret.java");
    @TempDir Path temporary;

    @Test @Timeout(240) void currentSourceAndCompleteShamirConsumers() throws Exception {
        Path evidence = Path.of(System.getProperty("sandbox.math.bc.byteField.output", "qa/math-optimization/target/current-byte-field")).toAbsolutePath();
        Files.createDirectories(evidence); Files.deleteIfExists(evidence.resolve("qualification.properties"));
        try (var checkout = PinnedGitRepository.cloneAtCommitCompact(temporary.resolve("bc"),
                verifiedSource(), "refs/heads/main", COMMIT)) {
            assertEquals(COMMIT, checkout.headCommit());
            Path core = checkout.directory().resolve("core/src/main/java");
            String original = Files.readString(core.resolve(TARGET));
            var compiler = new HashMap<String, String>(); JavaCore.setComplianceOptions("8", compiler);
            var parser = ASTParser.newParser(AST.getJLSLatest());
            parser.setEnvironment(new String[0], new String[] {core.toString()}, null, true);
            parser.setUnitName(TARGET); parser.setSource(original.toCharArray()); parser.setCompilerOptions(compiler); parser.setResolveBindings(true);
            var ast = (CompilationUnit) parser.createAST(null);
            assertTrue(Arrays.stream(ast.getProblems()).noneMatch(problem -> problem.isError()), () -> Arrays.toString(ast.getProblems()));
            var options = MathCleanUpOptions.parse(Map.of(MathCleanUpOptions.CLEANUP, "true", MathCleanUpOptions.MATHEMATICAL_OPT_IN, "true",
                MathCleanUpOptions.KINDS, "BYTE,INT", MathCleanUpOptions.GOAL, "LOWER_ESTIMATED_RUNTIME", MathCleanUpOptions.WORK_BUDGET, "2000000"), 8);
            var analysis = MathematicalAnalysis.analyze(ast, original, options, null, -1, 0,
                new MathematicalAnalysis.SourceEnvironment(TARGET, List.of(), List.of(core.toString()), List.of(), compiler));
            assertEquals(1, analysis.evidence().stream().filter(region -> region.proof() != null
                && region.proof().schemaRevision().equals("source-binary-field-power/1")).count(), analysis.diagnostics().toString());
            var document = new Document(original); var undo = analysis.newEdit().apply(document, TextEdit.CREATE_UNDO);
            String generated = document.get(); undo.apply(document); assertEquals(original, document.get());
            Path before = compile(evidence, "original", original, core), after = compile(evidence, "generated", generated, core);
            try (var left = loader(before); var right = loader(after)) {
                Object expected = left.loadClass("org.bouncycastle.crypto.threshold.ByteFieldProbe").getMethod("check").invoke(null);
                Object actual = right.loadClass("org.bouncycastle.crypto.threshold.ByteFieldProbe").getMethod("check").invoke(null);
                assertEquals(expected, actual);
                Files.writeString(evidence.resolve("functional.txt"), COMMIT + "\n" + actual + "\n");
            }
            var receipt = new Properties();
            receipt.setProperty("commit", COMMIT); receipt.setProperty("repository", "https://github.com/bcgit/bc-java.git");
            receipt.setProperty("original", before.toString()); receipt.setProperty("generated", after.toString());
            receipt.setProperty("java", System.getProperty("java.runtime.version"));
            try (var output = Files.newOutputStream(evidence.resolve("qualification.properties"))) { receipt.store(output, "Source-qualified complete Shamir consumers"); }
            Files.writeString(evidence.resolve("Polynomial.java"), generated);
        }
    }

    private static URI verifiedSource() throws Exception {
        String mirror = System.getProperty("sandbox.math.bc.sourceMirror");
        if (mirror == null) return URI.create("https://github.com/bcgit/bc-java.git");
        Path path = Path.of(mirror).toRealPath();
        try (var git = Git.open(path.toFile())) {
            assertEquals("https://github.com/bcgit/bc-java.git", git.getRepository().getConfig().getString("remote", "origin", "url"));
            assertEquals(COMMIT, git.getRepository().resolve("refs/heads/main").name());
            // cloneAtCommitCompact reads only the pinned committed objects, never the mirror's working files.
        }
        return path.toUri();
    }

    private static URLClassLoader loader(Path classes) throws Exception {
        return new URLClassLoader(new URL[] {classes.toUri().toURL()}, ClassLoader.getPlatformClassLoader());
    }
    private static Path compile(Path evidence, String label, String source, Path core) throws Exception {
        Path output = Files.createTempDirectory(evidence, label + "-");
        Path target = Files.writeString(output.resolve("Polynomial.java"), source);
        Path probe = Files.writeString(output.resolve("ByteFieldProbe.java"), PROBE);
        var args = new ArrayList<>(List.of("--release", "8", "-Xlint:-options", "-sourcepath", core.toString(), "-d", output.toString(), target.toString(), probe.toString()));
        for (String file : COHORT) args.add(core.resolve(PACKAGE + file).toString());
        assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null, args.toArray(String[]::new)));
        return output;
    }

    private static final String PROBE = """
        package org.bouncycastle.crypto.threshold;
        import java.util.Arrays;
        import java.util.ArrayList;
        import java.util.List;
        import java.util.function.Supplier;
        public final class ByteFieldProbe {
            public static List<String> check() throws Exception {
                List<String> result = new ArrayList<String>();
                for (ShamirSecretSplitter.Algorithm algorithm : ShamirSecretSplitter.Algorithm.values()) {
                    Polynomial polynomial = new Polynomial(algorithm);
                    long trace = 1;
                    for (int base = 0; base < 256; base++) for (int exponent = 0; exponent < 256; exponent++)
                        trace = 31 * trace + polynomial.gfPow(base, (byte) exponent);
                    result.add(Long.toString(trace));
                    for (int count : new int[] {1, 2, 3, 8, 16}) for (int width : new int[] {0, 1, 32, 256}) {
                        byte[] secret = new byte[width];
                        for (int i = 0; i < width; i++) secret[i] = (byte) (i * 43 + count);
                        ShamirSecretSplitter splitter = ShamirSecretSplitter.getInstance(algorithm, width, new TestRandom());
                        ShamirSplitSecret split = splitter.resplit(secret, count, count);
                        if (!Arrays.equals(secret, split.getSecret())) throw new AssertionError("reconstruction");
                        result.add(Arrays.toString(split.getSecret()));
                        for (int divisor : new int[] {0, 1, 17, 128, 255, 256, -239}) {
                            ShamirSplitSecret scaled = ShamirSplitSecret.getInstance(algorithm, split.getSecretShares().clone());
                            try { scaled.divide(divisor); result.add(Arrays.toString(scaled.getSecret())); }
                            catch (IllegalArgumentException failure) { result.add(failure.getMessage()); }
                        }
                    }
                }
                return result;
            }
            public static Supplier<byte[]> task(int field, int count, int width) {
                ShamirSecretSplitter.Algorithm algorithm = ShamirSecretSplitter.Algorithm.values()[field];
                ShamirSplitSecretShare[] shares = new ShamirSplitSecretShare[count];
                for (int i = 0; i < count; i++) {
                    byte[] row = new byte[width];
                    for (int j = 0; j < width; j++) row[j] = (byte) (i * 17 + j * 43);
                    shares[i] = new ShamirSplitSecretShare(row, i + 1);
                }
                final ShamirSplitSecret split = ShamirSplitSecret.getInstance(algorithm, shares);
                return new Supplier<byte[]>() {
                    public byte[] get() {
                        try { return split.getSecret(); }
                        catch (java.io.IOException failure) { throw new IllegalStateException(failure); }
                    }
                };
            }
            private static final class TestRandom extends java.security.SecureRandom {
                private static final long serialVersionUID = 1L;
                private int state = 0x13572468;
                public void nextBytes(byte[] bytes) {
                    for (int i = 0; i < bytes.length; i++) { state = state * 1664525 + 1013904223; bytes[i] = (byte) (state >>> 24); }
                }
            }
        }
        """;
}
