/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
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

/** Ordinary Apply/Undo on current HQC, with independent scalar oracles and complete KEM calls. */
@EnabledIfSystemProperty(named = "sandbox.math.bc.computedPacking.current", matches = "true")
class BouncyCastleComputedPackingCurrentTest {
    private static final String COMMIT = "156bb51e412b7a2d087282b0fd53c2122a2653ef";
    private static final String PACKAGE = "org/bouncycastle/pqc/crypto/hqc/";
    private static final String UNIT = PACKAGE + "ReedSolomon.java";
    @TempDir Path temporary;

    @Test @Timeout(240) void currentSourceAndCompleteHqcConsumers() throws Exception {
        Path evidence = Path.of(System.getProperty("sandbox.math.bc.computedPacking.output", "qa/math-optimization/target/current-computed-packing")).toAbsolutePath();
        Files.createDirectories(evidence); Files.deleteIfExists(evidence.resolve("receipt.txt"));
        try (var checkout = PinnedGitRepository.cloneAtCommitCompact(temporary.resolve("bc"), source(), "refs/heads/main", COMMIT)) {
            assertEquals(COMMIT, checkout.headCommit()); Path core = checkout.directory().resolve("core/src/main/java");
            String original = Files.readString(core.resolve(UNIT));
            var compiler = new HashMap<String, String>(); JavaCore.setComplianceOptions("8", compiler);
            var parser = ASTParser.newParser(AST.getJLSLatest());
            parser.setEnvironment(new String[0], new String[] {core.toString()}, null, true);
            parser.setUnitName(UNIT); parser.setSource(original.toCharArray()); parser.setCompilerOptions(compiler); parser.setResolveBindings(true);
            var ast = (CompilationUnit) parser.createAST(null);
            assertTrue(Arrays.stream(ast.getProblems()).noneMatch(problem -> problem.isError()), () -> Arrays.toString(ast.getProblems()));
            var options = MathCleanUpOptions.parse(Map.of(MathCleanUpOptions.CLEANUP, "true", MathCleanUpOptions.COMPUTED_BYTE_PACKING, "true",
                MathCleanUpOptions.KINDS, "BYTE,INT,LONG", MathCleanUpOptions.WORK_BUDGET, "40000000",
                MathCleanUpOptions.MAX_STATES, "20000", MathCleanUpOptions.TIMEOUT_SECONDS, "30"), 8);
            var analysis = MathematicalAnalysis.analyze(ast, original, options, null, -1, 0,
                new MathematicalAnalysis.SourceEnvironment(UNIT, List.of(), List.of(core.toString()), List.of(), compiler));
            var regions = analysis.evidence().stream().filter(region -> region.proof() != null
                && region.proof().schemaRevision().equals("computed-byte-packing/1")).toList();
            assertEquals(1, regions.size(), analysis.diagnostics().toString());
            assertEquals(3, regions.getFirst().sourcePlan().nodes().size(), "Both encoder loops and the syndrome loop must qualify");
            var document = new Document(original); var undo = analysis.newEdit().apply(document, TextEdit.CREATE_UNDO);
            String generated = document.get(); undo.apply(document); assertEquals(original, document.get());
            assertTrue(generated.contains("org.bouncycastle.math.raw.GF256AES.mulFx8("), "Reuse requires proved source, not a class-name whitelist");
            Path before = compile(evidence, "baseline", original, core), after = compile(evidence, "optimized", generated, core);
            try (var left = loader(before); var right = loader(after)) {
                String expected = (String) left.loadClass("org.bouncycastle.pqc.crypto.hqc.PackingProbe").getMethod("check").invoke(null);
                String actual = (String) right.loadClass("org.bouncycastle.pqc.crypto.hqc.PackingProbe").getMethod("check").invoke(null);
                assertEquals(expected, actual); Files.writeString(evidence.resolve("functional.txt"), actual);
            }
            Files.writeString(evidence.resolve("ReedSolomon.java"), generated);
            Files.writeString(evidence.resolve("receipt.txt"), "repository=https://github.com/bcgit/bc-java.git\ncommit=" + COMMIT
                + "\nsource=" + CorpusFiles.sha256(core.resolve(UNIT)) + "\njava=" + System.getProperty("java.runtime.version")
                + "\nloops=3\ncontract=" + MathCleanUpOptions.COMPUTED_BYTE_PACKING_CONTRACT + "\n");
        }
    }

    private static URI source() throws Exception {
        String mirror = System.getProperty("sandbox.math.bc.sourceMirror");
        if (mirror == null) return URI.create("https://github.com/bcgit/bc-java.git");
        Path path = Path.of(mirror).toRealPath();
        try (var git = Git.open(path.toFile())) {
            assertEquals("https://github.com/bcgit/bc-java.git", git.getRepository().getConfig().getString("remote", "origin", "url"));
            // cloneAtCommitCompact reads only the pinned committed objects, never the mirror's working files.
            assertEquals(COMMIT, git.getRepository().resolve("refs/heads/main").name());
        }
        return path.toUri();
    }
    private static URLClassLoader loader(Path classes) throws Exception { return new URLClassLoader(new URL[] {classes.toUri().toURL()}, ClassLoader.getPlatformClassLoader()); }
    private static Path compile(Path evidence, String label, String source, Path core) throws Exception {
        Path output = evidence.resolve(label); Files.createDirectories(output);
        Path target = Files.writeString(output.resolve("ReedSolomon.java"), source);
        Path probe = Files.writeString(output.resolve("PackingProbe.java"), PROBE);
        var args = new ArrayList<>(List.of("--release", "8", "-Xlint:-options", "-sourcepath", core.toString(), "-d", output.toString(), target.toString(), probe.toString()));
        assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null, args.toArray(String[]::new))); return output;
    }
    private static final String PROBE = """
        package org.bouncycastle.pqc.crypto.hqc;
        import java.util.Arrays;
        import java.util.Random;
        import java.security.SecureRandom;
        import org.bouncycastle.math.raw.GF256AES;
        public final class PackingProbe {
            public static String check() throws Exception {
                for (int scalar = 0; scalar < 256; scalar++) for (int value = 0; value < 256; value++) {
                    long expected = 0x0101010101010101L * product(scalar, value);
                    if (expected != GF256AES.mulFx8(scalar, 0x0101010101010101L * value)) throw new AssertionError("packed product");
                }
                Random random = new Random(0x484351); long trace = 1;
                java.lang.reflect.Method syndrome = ReedSolomon.class.getDeclaredMethod("computeSyndromes", int[].class, byte[].class, int.class, int.class, int[][].class);
                syndrome.setAccessible(true);
                for (int[] shape : new int[][] {{46,16,15}, {56,24,16}, {90,32,29}, {9,1,4}, {8,1,3}, {10,1,5}}) {
                    int n = shape[0], k = shape[1], rows = shape[2];
                    for (int trial = 0; trial < 16; trial++) {
                        byte[] message = new byte[k]; random.nextBytes(message);
                        int[] coefficients = new int[n-k]; for (int i=0;i<coefficients.length;i++) coefficients[i]=random.nextInt();
                        byte[] actual = new byte[n], expected = new byte[n];
                        ReedSolomon.encode(actual,message,n,k,coefficients);
                        for (int i=1;i<=k;i++) {
                            int scalar = (message[k-i] ^ (i==1 ? 0 : expected[n-k-1])) & 255; byte previous=0;
                            for (int j=0;j<n-k;j++) { byte next=expected[j]; expected[j]=(byte)(previous ^ product(scalar,coefficients[j])); previous=next; }
                        }
                        System.arraycopy(message,0,expected,n-k,k);
                        if (!Arrays.equals(expected,actual)) throw new AssertionError("encoder oracle");
                        int[][] matrix = new int[2*rows][n-1]; for (int[] row:matrix) for(int j=0;j<row.length;j++) row[j]=random.nextInt();
                        int[] got = new int[2*rows], want = new int[2*rows];
                        for(int i=0;i<got.length;i++) { got[i]=want[i]=random.nextInt(); want[i]^=actual[0]&255; for(int j=1;j<n;j++) want[i]^=product(actual[j]&255,matrix[i][j-1]); }
                        syndrome.invoke(null,got,actual,rows,n,matrix);
                        if (!Arrays.equals(want,got)) throw new AssertionError("syndrome oracle"); trace=31*trace+Arrays.hashCode(got);
                    }
                }
                StringBuilder result = new StringBuilder("65536 packed products; encoder and syndrome oracles; trace="+trace+"\\n");
                for (HQCParameters parameters : new HQCParameters[] {HQCParameters.hqc128,HQCParameters.hqc192,HQCParameters.hqc256}) {
                    TestRandom randomBytes = new TestRandom(); HQCKeyPairGenerator keys = new HQCKeyPairGenerator();
                    keys.init(new HQCKeyGenerationParameters(randomBytes,parameters)); org.bouncycastle.crypto.AsymmetricCipherKeyPair pair=keys.generateKeyPair();
                    HQCKEMGenerator generator = new HQCKEMGenerator(randomBytes);
                    HQCKEMExtractor extractor = new HQCKEMExtractor((HQCPrivateKeyParameters)pair.getPrivate());
                    for(int trial=0;trial<3;trial++) {
                        org.bouncycastle.crypto.SecretWithEncapsulation value=generator.generateEncapsulated(pair.getPublic());
                        byte[] ciphertext=value.getEncapsulation(), secret=value.getSecret();
                        if(!Arrays.equals(secret,extractor.extractSecret(ciphertext))) throw new AssertionError("KEM round trip");
                        result.append(Arrays.toString(ciphertext)).append(Arrays.toString(secret));
                        ciphertext[0]^=1; result.append(Arrays.toString(extractor.extractSecret(ciphertext))).append('\\n');
                    }
                }
                return result.toString();
            }
            private static int product(int a, int b) {
                int polynomial=0; for(int i=0;i<8;i++) for(int j=0;j<8;j++) if(((a>>>i)&1)!=0 && ((b>>>j)&1)!=0) polynomial^=1<<(i+j);
                for(int bit=14;bit>=8;bit--) if(((polynomial>>>bit)&1)!=0) polynomial^=0x11b<<(bit-8);
                return polynomial;
            }
            private static final class TestRandom extends SecureRandom {
                private static final long serialVersionUID=1L; private final Random source=new Random(0x484351);
                public void nextBytes(byte[] bytes) { source.nextBytes(bytes); }
            }
        }
        """;
}
