/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.math.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.SplittableRandom;
import java.util.Set;
import java.util.jar.JarFile;
import javax.tools.ToolProvider;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.eclipse.core.runtime.NullProgressMonitor;
import org.eclipse.jdt.core.JavaCore;
import org.eclipse.jdt.core.dom.*;
import org.eclipse.jface.text.Document;
import org.eclipse.text.edits.TextEdit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.osgi.framework.FrameworkUtil;
import org.sandbox.jdt.internal.corext.fix.math.MathCleanUpOptions;
import org.sandbox.jdt.internal.corext.fix.math.MathematicalAnalysis;
import de.regelsuche.sdk.optimization.NumericKind;
import de.regelsuche.sdk.optimization.OptimizationGoal;
import de.regelsuche.sdk.optimization.SafetyProfile;

/** Whole, unmodified production classes, actual Java cleanup and complete digest execution. */
class BouncyCastleRuntimeCorpusTest {
    private static final String PACKAGE = "org/bouncycastle/crypto/digests/";
    private static final List<String> FILES = List.of("SHA1Digest", "SHA256Digest", "LongDigest", "MD4Digest", "MD5Digest");
    private static final Map<String, Integer> CHANGES = Map.of("SHA1Digest", 2, "SHA256Digest", 1, "LongDigest", 2, "MD4Digest", 2, "MD5Digest", 2);
    @TempDir Path temporary;

    @Test void realProductionClassesAreOptimizedCompiledAndRunWithoutChangingConstants() throws Exception {
        Map<String, String> sources = productionSources();
        Path dependency = BouncyCastleFixture.BINARY.path();
        Path before = temporary.resolve("before"), after = temporary.resolve("after");
        int changed = 0;
        for (String name : FILES) {
            String source = sources.get(name);
            var analysis = analyze(name, source, dependency);
            assertEquals(CHANGES.get(name).intValue(), analysis.replacements().size(), name + ": " + analysis.diagnostics());
            assertEquals(analysis.replacements().size(), analysis.evidence().size());
            Document document = new Document(source);
            var undo = analysis.newEdit().apply(document, TextEdit.CREATE_UNDO);
            String generated = document.get(); undo.apply(document);
            assertEquals(source, document.get(), "byte-exact Undo");
            assertEquals(constants(name, source, dependency), constants(name, generated, dependency), "Authored constants must be preserved");
            assertFalse(generated.contains("de.regelsuche"));
            for (var evidence : analysis.evidence()) {
                assertTrue(evidence.cost().estimatedRuntimeImprovement());
                assertEquals(0, evidence.cost().checkWork());
                assertEquals(0, evidence.cost().fallbackOperations());
                assertFalse(evidence.replacement().contains("if"));
                assertFalse(evidence.replacement().contains("?"));
                assertFalse(evidence.replacement().contains("["));
            }
            assertFalse(analyze(name, generated, dependency).changed(), "Second cleanup must be stable");
            write(before.resolve(PACKAGE + name + ".java"), source);
            write(after.resolve(PACKAGE + name + ".java"), generated);
            changed += analysis.replacements().size();
        }
        assertEquals(9, changed);
        Path beforeClasses = compile(before, dependency), afterClasses = compile(after, dependency);
        try (var original = new IsolatedBC(beforeClasses, dependency); var replacement = new IsolatedBC(afterClasses, dependency)) {
            SplittableRandom random = new SplittableRandom(1657);
            for (String name : List.of("SHA1Digest", "SHA256Digest", "SHA384Digest", "SHA512Digest", "MD4Digest", "MD5Digest")) {
                for (int size : new int[]{0, 1, 3, 55, 56, 63, 64, 65, 111, 112, 127, 128, 129, 1024, 8192}) {
                    byte[] message = new byte[size];
                    for (int i = 0; i < message.length; i++) message[i] = (byte) random.nextInt(256);
                    byte[] expected = digest(original, name, message), actual = digest(replacement, name, message);
                    assertArrayEquals(expected, actual, name + ", message length " + size);
                    String standard = switch (name) { case "SHA1Digest" -> "SHA-1"; case "SHA256Digest" -> "SHA-256";
                        case "SHA384Digest" -> "SHA-384"; case "SHA512Digest" -> "SHA-512"; case "MD5Digest" -> "MD5"; default -> null; };
                    if (standard != null) assertArrayEquals(MessageDigest.getInstance(standard).digest(message), actual);
                }
            }
        }
        String export = System.getProperty("sandbox.math.production.output", System.getenv("MATH_BC_ARCHIVE_OUTPUT"));
        if (export != null) for (String name : FILES) {
            write(Path.of(export).resolve("original/" + PACKAGE + name + ".java"), Files.readString(before.resolve(PACKAGE + name + ".java"), StandardCharsets.UTF_8));
            write(Path.of(export).resolve("generated/" + PACKAGE + name + ".java"), Files.readString(after.resolve(PACKAGE + name + ".java"), StandardCharsets.UTF_8));
        }
    }

    @Test void documentedInputsAreUnmodifiedEntriesOfThePinnedProductionArchive() throws Exception {
        Map<String, String> sources = productionSources();
        Path root = checkout();
        Path sdk = root.resolve("sandbox_math_cleanup/lib");
        var mapper = new ObjectMapper();
        var qualification = mapper.readTree(sdk.resolve("qualification.json").toFile());
        String sdkHash;
        var installed = FrameworkUtil.getBundle(OptimizationGoal.class);
        if (installed == null) {
            var jar = OptimizationGoal.class.getProtectionDomain().getCodeSource().getLocation();
            sdkHash = digest(Files.readAllBytes(Path.of(jar.toURI())));
        } else {
            var entry = Objects.requireNonNull(installed.getEntry("lib/regelsuche-optimization-sdk.jar"),
                    "The mathematics bundle must contain the released SDK");
            try (var input = entry.openStream()) {
                sdkHash = digest(input.readAllBytes());
            }
        }
        assertEquals(qualification.required("jarSha256").asText(), sdkHash, "Qualified SDK artifact");
        List<SdkIdentity> screenshotQualifications = screenshotQualifications(sdk, qualification);
        Path directory = root.resolve("sandbox_eclipse_help_swtbot_test/fixtures/mathematics");
        Path gallery = root.resolve("sandbox_math_cleanup_help/images");
        try (var entries = Files.list(directory)) {
            var fixtures = entries.filter(Files::isDirectory).sorted().toList();
            assertEquals(5, fixtures.size());
            for (Path fixture : fixtures) {
                var metadata = new java.util.Properties();
                try (var reader = Files.newBufferedReader(fixture.resolve("example.properties"), StandardCharsets.UTF_8)) { metadata.load(reader); }
                String file = metadata.getProperty("fileName");
                assertNotNull(file);
                String expected = sources.get(file.replace(".java", ""));
                assertNotNull(expected, file);
                assertEquals(expected, Files.readString(fixture.resolve("before.java.txt"), StandardCharsets.UTF_8), fixture.toString());

                String id = Objects.requireNonNull(fixture.getFileName(), "Fixture directory must have a name").toString();
                var evidence = mapper.readTree(gallery.resolve(id + ".provenance.json").toFile()).required("evidence");
                assertQualifiedScreenshotSdk(evidence, screenshotQualifications, id);
                assertEquals(expected, evidence.required("before").asText(), fixture + ": captured production source");
                assertEquals(digest(Files.readAllBytes(gallery.resolve(id + ".png"))), evidence.required("screenshotSha256").asText(),
                        fixture + ": screenshot content");
            }
        }
    }

    @Test void screenshotSdkProvenanceAcceptsCurrentAndHistoricalQualifications() throws IOException {
        Path sdk = checkout().resolve("sandbox_math_cleanup/lib");
        var mapper = new ObjectMapper();
        var current = mapper.readTree(sdk.resolve("qualification.json").toFile());
        var historical = mapper.readTree(sdk.resolve("qualification-0.5.3.json").toFile());
        var previous = mapper.readTree(sdk.resolve("qualification-2026-11-26-guarded-field.json").toFile());
        var parity = mapper.readTree(sdk.resolve("qualification-2026-11-27-parity-observations.json").toFile());
        var byteTable = mapper.readTree(sdk.resolve("qualification-2026-11-28-byte-table.json").toFile());
        var qualified = screenshotQualifications(sdk, current);
        var checkedPlans = mapper.readTree(sdk.resolve("qualification-5ea2e01f.json").toFile());
        var released = mapper.readTree(sdk.resolve("qualification-0.5.4.json").toFile());
        var barrett = mapper.readTree(sdk.resolve("qualification-d6187057.json").toFile());
        assertQualifiedScreenshotSdk(screenshotEvidence(SdkIdentity.fromQualification(barrett)), qualified, "Barrett source capture");
        assertQualifiedScreenshotSdk(screenshotEvidence(SdkIdentity.fromQualification(checkedPlans)), qualified, "checked plans capture");
        assertQualifiedScreenshotSdk(screenshotEvidence(SdkIdentity.fromQualification(released)), qualified, "0.5.4 release capture");
        assertQualifiedScreenshotSdk(screenshotEvidence(SdkIdentity.fromQualification(byteTable)), qualified, "byte table capture");
        assertQualifiedScreenshotSdk(screenshotEvidence(SdkIdentity.fromQualification(parity)), qualified, "parity observation capture");
        assertQualifiedScreenshotSdk(screenshotEvidence(SdkIdentity.fromQualification(current)), qualified, "current capture");
        assertQualifiedScreenshotSdk(screenshotEvidence(SdkIdentity.fromQualification(historical)), qualified, "historical capture");
        assertQualifiedScreenshotSdk(screenshotEvidence(SdkIdentity.fromQualification(previous)), qualified, "previous source pin capture");
    }

    @Test void screenshotSdkProvenanceRejectsMixedAndUnknownQualifications() throws IOException {
        Path sdk = checkout().resolve("sandbox_math_cleanup/lib");
        var current = new ObjectMapper().readTree(sdk.resolve("qualification.json").toFile());
        var qualified = screenshotQualifications(sdk, current);
        var live = qualified.getFirst();
        for (var revision : qualified)
            for (var artifact : qualified)
                if (!revision.equals(artifact)) assertThrows(AssertionError.class, () -> assertQualifiedScreenshotSdk(
                        screenshotEvidence(new SdkIdentity(revision.sourceRevision(), artifact.jarSha256())), qualified, "mixed capture"));
        assertThrows(AssertionError.class, () -> assertQualifiedScreenshotSdk(
                screenshotEvidence(new SdkIdentity("0".repeat(40), live.jarSha256())), qualified, "unknown revision"));
        assertThrows(AssertionError.class, () -> assertQualifiedScreenshotSdk(
                screenshotEvidence(new SdkIdentity(live.sourceRevision(), "0".repeat(64))), qualified, "unknown artifact"));
    }

    private static List<SdkIdentity> screenshotQualifications(Path sdk, JsonNode currentQualification) throws IOException {
        var mapper = new ObjectMapper();
        var historical = mapper.readTree(sdk.resolve("qualification-0.5.3.json").toFile());
        var previous = mapper.readTree(sdk.resolve("qualification-2026-11-26-guarded-field.json").toFile());
        var parity = mapper.readTree(sdk.resolve("qualification-2026-11-27-parity-observations.json").toFile());
        var byteTable = mapper.readTree(sdk.resolve("qualification-2026-11-28-byte-table.json").toFile());
        var sourcePin = mapper.readTree(sdk.resolve("qualification-716bda33.json").toFile());
        var checkedPlans = mapper.readTree(sdk.resolve("qualification-5ea2e01f.json").toFile());
        var modularPowers = mapper.readTree(sdk.resolve("qualification-1f20f6f7.json").toFile());
        var released = mapper.readTree(sdk.resolve("qualification-0.5.4.json").toFile());
        var barrett = mapper.readTree(sdk.resolve("qualification-d6187057.json").toFile());
        return List.of(SdkIdentity.fromQualification(currentQualification), SdkIdentity.fromQualification(sourcePin),
                SdkIdentity.fromQualification(barrett),
                SdkIdentity.fromQualification(modularPowers),
                SdkIdentity.fromQualification(checkedPlans),
                SdkIdentity.fromQualification(released),
                SdkIdentity.fromQualification(byteTable),
                SdkIdentity.fromQualification(parity),
                SdkIdentity.fromQualification(previous), SdkIdentity.fromQualification(historical));
    }

    private static JsonNode screenshotEvidence(SdkIdentity sdk) {
        return new ObjectMapper().createObjectNode().put("sdkOptimizationSourceRevision", sdk.sourceRevision())
                .put("sdkSha256", sdk.jarSha256());
    }

    private static void assertQualifiedScreenshotSdk(JsonNode evidence, List<SdkIdentity> qualified, String screenshot) {
        var captured = new SdkIdentity(evidence.required("sdkOptimizationSourceRevision").asText(),
                evidence.required("sdkSha256").asText());
        assertTrue(qualified.contains(captured), () -> "Screenshot SDK qualification for " + screenshot
                + " is " + captured + ", expected one of " + qualified);
    }

    private record SdkIdentity(String sourceRevision, String jarSha256) {
        private static SdkIdentity fromQualification(JsonNode qualification) {
            return new SdkIdentity(qualification.required("sourceRevision").asText(), qualification.required("jarSha256").asText());
        }
    }

    /** Read real source entries instead of retaining a second, drifting copy of each class. */
    private static Map<String, String> productionSources() throws Exception {
        Path fixture = checkout().resolve("sandbox_math_cleanup_test/fixtures/bcprov-1.85.2");
        var provenance = new com.fasterxml.jackson.databind.ObjectMapper().readTree(fixture.resolve("provenance.json").toFile());
        Path archive = BouncyCastleFixture.SOURCES.path();
        assertTrue(Set.of(provenance.required("sourceArchiveSha256").asText(), provenance.required("mavenSourceArchiveSha256").asText())
                .contains(digest(Files.readAllBytes(archive))), "Expected a pinned Orbit or Maven 1.85.2 source archive");
        Map<String, String> sources = new java.util.LinkedHashMap<>();
        try (var jar = new JarFile(archive.toFile())) {
            for (String name : FILES) {
                var entry = jar.getJarEntry(PACKAGE + name + ".java");
                assertNotNull(entry, name);
                try (var input = jar.getInputStream(entry)) {
                    byte[] bytes = input.readAllBytes();
                    assertEquals(provenance.get("files").get(name + ".java").asText(), digest(bytes), name);
                    sources.put(name, new String(bytes, java.nio.charset.StandardCharsets.UTF_8));
                }
            }
            String name = "SimplifiedShallueVanDeWoestijneMapToCurve";
            try (var input = jar.getInputStream(jar.getJarEntry("org/bouncycastle/crypto/hash2curve/impl/" + name + ".java"))) {
                byte[] bytes = input.readAllBytes();
                assertEquals("6cd8fbd459615e6936bd8eeea7413ea6a85dc91e6dd558de7d6c118c4d523119", digest(bytes));
                sources.put(name, new String(bytes, java.nio.charset.StandardCharsets.UTF_8));
            }
        }
        return Map.copyOf(sources);
    }

    private static String digest(byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }

    private static MathematicalAnalysis.Analysis analyze(String name, String source, Path dependency) {
        var options = new MathCleanUpOptions(true, Set.of(NumericKind.INT, NumericKind.LONG), SafetyProfile.PRESERVE_JAVA,
                OptimizationGoal.LOWER_ESTIMATED_RUNTIME, 1_000_000L, 20_000, false, 17, List.of());
        var environment = new MathematicalAnalysis.SourceEnvironment(PACKAGE + name + ".java", List.of(dependency.toString()), List.of(), List.of(),
                StrictCompilerOptions.options(17));
        var analysis = MathematicalAnalysis.analyze(parse(name, source, dependency, environment.compilerOptions()),
                source, options, new NullProgressMonitor(), -1, 0, environment);
        assertEquals(environment.compilerOptions(), analysis.compilerOptions());
        return analysis;
    }
    private static CompilationUnit parse(String name, String source, Path dependency) {
        var options = new HashMap<String, String>(); JavaCore.setComplianceOptions(JavaCore.VERSION_17, options);
        return parse(name, source, dependency, options);
    }
    private static CompilationUnit parse(String name, String source, Path dependency, Map<String, String> compilerOptions) {
        var parser = ASTParser.newParser(AST.getJLSLatest()); parser.setKind(ASTParser.K_COMPILATION_UNIT);
        parser.setUnitName(PACKAGE + name + ".java"); parser.setSource(source.toCharArray());
        parser.setEnvironment(new String[]{dependency.toString()}, new String[0], null, true); parser.setResolveBindings(true);
        parser.setCompilerOptions(compilerOptions);
        var ast = (CompilationUnit) parser.createAST(null);
        for (var problem : ast.getProblems()) assertFalse(problem.isError(), problem.toString());
        return ast;
    }
    private static List<String> constants(String name, String source, Path dependency) {
        var constants = new java.util.ArrayList<String>();
        parse(name, source, dependency).accept(new ASTVisitor() {
            @Override public boolean visit(VariableDeclarationFragment declaration) {
                var initializer = declaration.getInitializer();
                if (initializer != null && initializer.resolveConstantExpressionValue() != null)
                    constants.add(declaration.getName() + "=" + source.substring(initializer.getStartPosition(), initializer.getStartPosition() + initializer.getLength()));
                return true;
            }
        });
        return constants;
    }
    private Path compile(Path source, Path dependency) throws IOException {
        Path classes = Files.createDirectory(source.resolve("classes"));
        var arguments = new java.util.ArrayList<>(List.of("--release", "17", "-cp", dependency.toString(), "-d", classes.toString()));
        for (String name : FILES) arguments.add(source.resolve(PACKAGE + name + ".java").toString());
        assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null, arguments.toArray(String[]::new)));
        return classes;
    }
    private static byte[] digest(ClassLoader loader, String name, byte[] message) throws Exception {
        Class<?> type = loader.loadClass("org.bouncycastle.crypto.digests." + name);
        Object digest = type.getConstructor().newInstance();
        Method update = type.getMethod("update", byte[].class, int.class, int.class);
        // Exercise buffering as well as complete blocks.
        int first = message.length / 3; update.invoke(digest, message, 0, first); update.invoke(digest, message, first, message.length - first);
        byte[] output = new byte[(Integer) type.getMethod("getDigestSize").invoke(digest)];
        type.getMethod("doFinal", byte[].class, int.class).invoke(digest, output, 0);
        return output;
    }
    private static Path checkout() {
        String configured = System.getProperty("sandbox.repository.root");
        if (configured != null) return Path.of(configured);
        for (Path current = Path.of("").toAbsolutePath(); current != null; current = current.getParent())
            if (Files.isDirectory(current.resolve("sandbox_math_cleanup_test/fixtures/bcprov-1.85.2"))) return current;
        throw new IllegalStateException("Sandbox checkout required for pinned production fixtures");
    }
    private static void write(Path path, String value) throws IOException {
        Path parent = path.getParent();
        if (parent != null) Files.createDirectories(parent);
        Files.writeString(path, value, StandardCharsets.UTF_8);
    }

    /** Load every BC class in one isolated namespace. The fixture classes are unsigned
     * compiler output, so signed archive protection domains cannot be mixed in its package.
     * This changes no class bytes and never alters the installed BC dependency. */
    private static final class IsolatedBC extends ClassLoader implements AutoCloseable {
        private final Path classes; private final JarFile dependency;
        IsolatedBC(Path classes, Path dependency) throws IOException { super(ClassLoader.getPlatformClassLoader()); this.classes=classes; this.dependency=new JarFile(dependency.toFile()); }
        @Override protected Class<?> findClass(String name) throws ClassNotFoundException {
            if (!name.startsWith("org.bouncycastle.")) throw new ClassNotFoundException(name);
            String path=name.replace('.', '/')+".class";
            try {
                byte[] bytes;
                if(Files.isRegularFile(classes.resolve(path))) bytes=Files.readAllBytes(classes.resolve(path));
                else { var entry=dependency.getJarEntry(path); if(entry==null) throw new ClassNotFoundException(name);
                    try(var input=dependency.getInputStream(entry)){bytes=input.readAllBytes();} }
                return defineClass(name,bytes,0,bytes.length);
            } catch(IOException error){throw new ClassNotFoundException(name,error);}
        }
        @Override public void close() throws IOException { dependency.close(); }
    }
}
