/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.internal.corext.fix.math;

import static org.junit.jupiter.api.Assertions.*;
import java.math.BigInteger;
import java.net.URI;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Random;
import org.eclipse.jdt.core.JavaCore;
import org.eclipse.jdt.core.dom.*;
import org.eclipse.jface.text.Document;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;
import org.sandbox.jdt.triggerpattern.test.policy.PinnedGitRepository;

/** Current limb-backed upstream acceptance; acquisition is an explicit Maven qualification. */
@EnabledIfSystemProperty(named = "sandbox.math.current.binary", matches = ".+")
class JavaOrderedPowerCurrentTest {
    private static final String COMMIT = "156bb51e412b7a2d087282b0fd53c2122a2653ef";
    private static final String ENTRY = "org/bouncycastle/crypto/bls/Fp2Element.java";
    @TempDir Path directory;

    @Test void currentLimbBackedSourceAppliesCompilesAndPreservesExactRootsAndDecompression() throws Exception {
        URI remote = URI.create(System.getProperty("sandbox.math.current.remote", "https://github.com/bcgit/bc-java.git"));
        Path binary = Path.of(System.getProperty("sandbox.math.current.binary"));
        Path output = Path.of(System.getProperty("sandbox.math.current.output", "qa/math-optimization/target/current-ordered-power"));
        try (var fixture = PinnedGitRepository.cloneAtCommitCompact(directory.resolve("upstream"), remote, "refs/heads/main", COMMIT)) {
            assertEquals(COMMIT, fixture.headCommit());
            Path root = fixture.directory().resolve("core/src/main/java"), file = root.resolve(ENTRY);
            String source = Files.readString(file);
            var environment = new MathematicalAnalysis.SourceEnvironment(file.toString(), List.of(binary.toString()),
                List.of(root.toString()), List.of("UTF-8"));
            var parser = ASTParser.newParser(AST.getJLSLatest()); parser.setSource(source.toCharArray());
            parser.setUnitName(file.toString()); parser.setResolveBindings(true);
            parser.setEnvironment(new String[]{binary.toString()}, new String[]{root.toString()}, new String[]{"UTF-8"}, true);
            var compiler = new HashMap<String, String>(); JavaCore.setComplianceOptions("17", compiler); parser.setCompilerOptions(compiler);
            var ast = (CompilationUnit)parser.createAST(null);
            for (var problem : ast.getProblems()) assertFalse(problem.isError(), problem.toString());
            var automatic = MathematicalAnalysis.analyze(ast, source, JavaValueAlgebraProofTest.options(), null, -1, 0, environment);
            assertFalse(automatic.evidence().stream().anyMatch(JavaOrderedPowerOptimizer::isRegion));
            assertTrue(automatic.diagnostics().stream().anyMatch(diagnostic -> diagnostic.code().equals("ORDERED_POWER_EXPANSION_LIMIT")));
            var analysis = MathematicalAnalysis.prepareOrderedPowerCandidates(ast, source, JavaValueAlgebraProofTest.options(), null, environment);
            assertEquals(1, analysis.evidence().stream().filter(JavaOrderedPowerOptimizer::isRegion).count(), analysis.diagnostics().toString());
            var document = new Document(source); var undo = analysis.newEdit().apply(document); String generated = document.get();
            undo.apply(document); assertEquals(source, document.get());
            BigInteger modulus = new BigInteger("1a0111ea397fe69a4b1ba7b6434bacd764774b84f38512bf6730d2a0f6b0f6241eabfffeb153ffffb9feffffffffaaab", 16);
            assertTrue(generated.contains(modulus.subtract(BigInteger.valueOf(3)).shiftRight(2).toString()));
            assertTrue(generated.contains(modulus.subtract(BigInteger.ONE).shiftRight(1).toString()));
            Files.createDirectories(output);
            Path original = compile(output.resolve("original"), source, binary);
            Path candidate = compile(output.resolve("ordered"), generated, binary);
            assertEquals(execute(original, binary), execute(candidate, binary));
            Path bridges = output.resolve("bridges"); Files.createDirectories(bridges);
            assertEquals(0, javax.tools.ToolProvider.getSystemJavaCompiler().run(null, null, null,
                "--release", "8", "-Xlint:all,-options", "-Werror", "-proc:none", "-cp", binary.toString(), "-d", bridges.toString(),
                "qa/math-optimization/fixtures/current-bls/CurrentBlsCalls.java"));
            try (var loader = new URLClassLoader(new java.net.URL[]{bridges.toUri().toURL(), binary.toUri().toURL()}, ClassLoader.getPlatformClassLoader())) {
                loader.loadClass("CurrentBlsCalls").getMethod("main", String[].class)
                    .invoke(null, (Object)new String[]{output.resolve("inputs").toAbsolutePath().toString()});
            }
            Files.writeString(output.resolve("receipt.properties"), "upstream=" + COMMIT + "\nsource.sha256=" + JavaComputationTask.hash(source)
                + "\ngenerated.sha256=" + JavaComputationTask.hash(generated) + "\nproof=ordered-power-trace/1\nautomatic.selection=rejected-code-expansion\nroots=35\ndecompressions=32\n");
        }
    }
    private static Path compile(Path output, String source, Path binary) throws Exception {
        Path file = output.resolve("src").resolve(ENTRY), classes = output.resolve("classes");
        Files.createDirectories(file.getParent()); Files.createDirectories(classes); Files.writeString(file, source);
        assertEquals(0, javax.tools.ToolProvider.getSystemJavaCompiler().run(null, null, null, "--release", "8", "-Xlint:-options",
            "-proc:none", "-cp", binary.toString(), "-d", classes.toString(), file.toString()));
        return classes;
    }
    private static List<String> execute(Path classes, Path binary) throws Exception {
        try (var loader = new URLClassLoader(new java.net.URL[]{classes.toUri().toURL(), binary.toUri().toURL()}, ClassLoader.getPlatformClassLoader())) {
            var type = loader.loadClass("org.bouncycastle.crypto.bls.Fp2Element");
            var make = type.getMethod("of", BigInteger.class, BigInteger.class); var root = type.getMethod("sqrtOrNull");
            var first = type.getMethod("c0"); var second = type.getMethod("c1");
            BigInteger modulus = (BigInteger)type.getField("P").get(null); var random = new Random(1210381);
            var results = new ArrayList<String>();
            for (int i = 0; i < 35; i++) {
                BigInteger a = i < 3 ? BigInteger.valueOf(i) : new BigInteger(381, random).mod(modulus);
                BigInteger b = i < 3 ? BigInteger.ZERO : new BigInteger(381, random).mod(modulus);
                Object value = make.invoke(null, a, b), squaredRoot = root.invoke(value);
                results.add(squaredRoot == null ? "null" : first.invoke(squaredRoot) + ":" + second.invoke(squaredRoot));
            }
            var point = loader.loadClass("org.bouncycastle.crypto.bls.BLS12_381G2Point");
            Object generator = loader.loadClass("org.bouncycastle.crypto.bls.BLS12_381G2").getMethod("getGenerator").invoke(null);
            var multiply = point.getMethod("multiply", BigInteger.class);
            var serialization = loader.loadClass("org.bouncycastle.crypto.bls.BLS12_381Serialization");
            var encode = serialization.getMethod("compressG2", point); var decode = serialization.getMethod("decompressG2", byte[].class);
            for (int i = 0; i < 16; i++) {
                byte[] encoded = (byte[])encode.invoke(null, multiply.invoke(generator, BigInteger.valueOf(i)));
                for (int sign = 0; sign < 2; sign++) {
                    byte[] input = encoded.clone(); if (i != 0 && sign != 0) input[0] ^= 0x20;
                    Object decoded = decode.invoke(null, (Object)input);
                    results.add(java.util.HexFormat.of().formatHex((byte[])encode.invoke(null, decoded)));
                }
            }
            return results;
        }
    }
}
