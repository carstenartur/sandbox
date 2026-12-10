/* SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.bootstrap;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.jar.Manifest;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import org.eclipse.jgit.api.Git;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;

class SdkBootstrapTest {
    @TempDir Path temp;

    @Test
    @ResourceLock(Resources.SYSTEM_PROPERTIES)
    void runsTheWrapperFromEmbeddedMaven() throws Exception {
        Path sandbox = Path.of("../..").toRealPath();
        Path project = Files.createDirectory(temp.resolve("wrapper project"));
        Path localRepository = Files.createDirectory(temp.resolve("wrapper repository"));
        Files.writeString(project.resolve("pom.xml"), """
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                  <modelVersion>4.0.0</modelVersion>
                  <groupId>org.sandbox</groupId>
                  <artifactId>bootstrap-wrapper-fixture</artifactId>
                  <version>1</version>
                </project>
                """);
        Path settings = temp.resolve("missing-settings.xml");
        String previous = System.setProperty("maven.home", "EMBEDDED");
        try {
            var maven = new SdkBootstrap.Maven(sandbox, localRepository, settings, settings, List.of());
            assertDoesNotThrow(() -> maven.run(project, List.of("--offline", "validate"), Map.of(), false));
        } finally {
            if (previous == null) {
                System.clearProperty("maven.home");
            } else {
                System.setProperty("maven.home", previous);
            }
        }
    }

    @Test
    void freshCustomRepositoryIsPopulatedOnceAndConflictingBytesAreRejected() throws Exception {
        Path repo = temp.resolve("different Maven repository");
        Path build = Files.createDirectory(temp.resolve("verified build"));
        var contents = new LinkedHashMap<String, String>();
        for (String name : new String[] {"parent.pom", "sdk.pom", "sdk.jar"}) {
            Path file = Files.writeString(build.resolve(name), name);
            contents.put(name, SdkBootstrap.sha256(file));
        }
        AtomicInteger builds = new AtomicInteger();
        SdkBootstrap.Acquisition acquire = () -> {
            builds.incrementAndGet();
            Files.createDirectories(repo);
            for (String name : contents.keySet()) Files.copy(build.resolve(name), repo.resolve(name));
        };
        SdkBootstrap.ensure(repo, contents, false, acquire);
        SdkBootstrap.ensure(repo, contents, false, acquire);
        assertEquals(1, builds.get());
        Files.writeString(repo.resolve("sdk.pom"), "different dependency model");
        assertThrows(IOException.class, () -> SdkBootstrap.ensure(repo, contents, false, acquire));
        Files.delete(repo.resolve("parent.pom"));
        assertThrows(IOException.class, () -> SdkBootstrap.ensure(repo, contents, false, acquire));
        assertEquals(1, builds.get());
        Files.delete(repo.resolve("sdk.pom"));
        assertThrows(IOException.class, () -> SdkBootstrap.ensure(repo, contents, false, () -> {}));
    }

    @Test
    void selectedSettingsProfilesRetainExplicitDeactivations() {
        var profiles = new ArrayList<String>();
        SdkBootstrap.addRequestedProfiles(profiles, "profiles=[]", "");
        SdkBootstrap.addRequestedProfiles(profiles, "profiles=[office, first, second]", "");
        SdkBootstrap.addRequestedProfiles(profiles, "profiles=[office]", "!");
        assertEquals(List.of("office", "first", "second", "!office"), profiles);
    }

    @Test
    void ciCanReplaceAnOlderSourceSnapshotAtTheSameMavenCoordinate() throws Exception {
        Path cached = Files.writeString(temp.resolve("sdk.jar"), "new source snapshot");
        var contents = Map.of("sdk.jar", SdkBootstrap.sha256(cached));
        Files.writeString(cached, "older source snapshot");
        assertThrows(IOException.class, () -> SdkBootstrap.ensure(temp, contents, true, () -> {}));
        SdkBootstrap.ensure(temp, contents, true, () -> Files.writeString(cached, "new source snapshot"));
        assertEquals(contents.get("sdk.jar"), SdkBootstrap.sha256(cached));
    }

    @Test
    void checkoutChecksTheExactTreeBeforeUsingSource() throws Exception {
        Path remote = temp.resolve("upstream");
        try (Git fixture = Git.init().setDirectory(remote.toFile()).call()) {
            Files.writeString(remote.resolve("pom.xml"), "<project/>\n");
            fixture.add().addFilepattern("pom.xml").call();
            var pin = fixture.commit().setMessage("first").setAuthor("test", "test@example.org")
                    .setCommitter("test", "test@example.org").call();
            Files.writeString(remote.resolve("pom.xml"), "changed\n");
            fixture.add().addFilepattern("pom.xml").call();
            fixture.commit().setMessage("second").setAuthor("test", "test@example.org")
                    .setCommitter("test", "test@example.org").call();
            Path checked = temp.resolve("checked");
            SdkBootstrap.checkout(checked, remote.toUri().toString(), pin.name(), pin.getTree().name());
            assertEquals("<project/>\n", Files.readString(checked.resolve("pom.xml")));
            assertThrows(IOException.class, () -> SdkBootstrap.checkout(temp.resolve("wrong"),
                    remote.toUri().toString(), pin.name(), "0".repeat(40)));
            Path reverseIndex = checked.resolve(".git/objects/pack/fixture.rev");
            Files.writeString(reverseIndex, "read-only pack index");
            assertTrue(reverseIndex.toFile().setReadOnly());
            SdkBootstrap.removeCheckout(checked);
            assertTrue(Files.notExists(checked));
        }
    }

    @Test
    void qualificationPinsCompleteDescriptorAndRuntimeClosure() throws Exception {
        var receipt = SdkBootstrap.Receipt.read(Path.of("../../sandbox_math_cleanup/lib/qualification.json"));
        assertEquals(15, receipt.files().size());
        assertTrue(receipt.jars().containsKey("regelsuche-measurement-core"));
        assertTrue(receipt.files().containsValue(receipt.sdkHash()));
        assertThrows(IOException.class, () -> SdkBootstrap.ensure(temp, Map.of("absent", "0".repeat(64)), false, () -> {}));
    }

    @Test
    void centralRequiresAnImmutableReleaseCoordinateAndTheFullClosure() throws IOException {
        var mapper = new ObjectMapper();
        var fixture = receiptFixture();
        fixture.put("distribution", "Maven Central");
        fixture.put("version", "12.34.56");
        fixture.put("artifact", "io.github.carstenartur:regelsuche-optimization-sdk:12.34.56");
        Path file = temp.resolve("receipt.json");
        mapper.writeValue(file.toFile(), fixture);
        assertTrue(SdkBootstrap.Receipt.read(file).published());
        fixture.put("version", "12.34.56-SNAPSHOT");
        fixture.put("artifact", "io.github.carstenartur:regelsuche-optimization-sdk:12.34.56-SNAPSHOT");
        mapper.writeValue(file.toFile(), fixture);
        assertThrows(IOException.class, () -> SdkBootstrap.Receipt.read(file));
        fixture.put("version", "12.34.56");
        fixture.put("artifact", "io.github.carstenartur:regelsuche-optimization-sdk:12.34.56");
        ((ObjectNode) fixture.required("pomSha256")).remove("regelsuche-parent");
        mapper.writeValue(file.toFile(), fixture);
        assertThrows(IOException.class, () -> SdkBootstrap.Receipt.read(file));
    }

    @Test
    void sourceSnapshotPinsMeasurementAndEveryJarDescriptor() throws IOException {
        var fixture = receiptFixture();
        Path file = temp.resolve("source-receipt.json");
        var mapper = new ObjectMapper();
        mapper.writeValue(file.toFile(), fixture);
        var receipt = SdkBootstrap.Receipt.read(file);
        assertFalse(receipt.published());
        assertEquals(7, receipt.jars().size());
        assertEquals(8, receipt.poms().size());
        assertTrue(receipt.files().containsKey("io/github/carstenartur/regelsuche-measurement-core/1.2.3-SNAPSHOT/regelsuche-measurement-core-1.2.3-SNAPSHOT.jar"));
        for (String id : receipt.jars().keySet()) {
            var changed = fixture.deepCopy();
            ((ArrayNode) changed.required("artifacts")).removeAll();
            for (var entry : fixture.required("artifacts")) if (!entry.required("artifactId").asText().equals(id))
                ((ArrayNode) changed.required("artifacts")).add(entry.deepCopy());
            mapper.writeValue(file.toFile(), changed);
            assertThrows(IOException.class, () -> SdkBootstrap.Receipt.read(file), "Missing runtime jar " + id);
            changed = fixture.deepCopy();
            ((ObjectNode) changed.required("pomSha256")).remove(id);
            mapper.writeValue(file.toFile(), changed);
            assertThrows(IOException.class, () -> SdkBootstrap.Receipt.read(file), "Missing runtime descriptor " + id);
        }
        for (boolean duplicate : List.of(false, true)) {
            var changed = fixture.deepCopy();
            var entry = ((ArrayNode) changed.required("artifacts")).addObject();
            entry.put("artifactId", duplicate ? "regelsuche-measurement-core" : "regelsuche-unqualified").put("sha256", "0".repeat(64));
            mapper.writeValue(file.toFile(), changed);
            assertThrows(IOException.class, () -> SdkBootstrap.Receipt.read(file));
        }
    }

    @Test
    void privateBundleClasspathIncludesExactlyTheQualifiedProjectJars() throws IOException {
        Path file = temp.resolve("receipt.json");
        new ObjectMapper().writeValue(file.toFile(), receiptFixture());
        var expected = new java.util.HashSet<String>();
        SdkBootstrap.Receipt.read(file).jars().keySet().forEach(id -> expected.add("lib/" + id + ".jar"));
        try (var input = Files.newInputStream(Path.of("../../sandbox_math_cleanup/META-INF/MANIFEST.MF"))) {
            String classpath = new Manifest(input).getMainAttributes().getValue("Bundle-ClassPath");
            var actual = java.util.Arrays.stream(classpath.split(",")).map(String::trim).filter(path -> path.startsWith("lib/regelsuche-")).toList();
            assertEquals(expected, Set.copyOf(actual));
            assertEquals(expected.size(), actual.size(), "No duplicate embedded runtime jars");
        }
        var packaging = new Properties();
        try (var input = Files.newInputStream(Path.of("../../sandbox_math_cleanup/build.properties"))) {
            packaging.load(input);
        }
        var included = java.util.Arrays.stream(packaging.getProperty("bin.includes").split(","))
            .map(String::trim).filter(path -> path.startsWith("lib/regelsuche-")).toList();
        assertEquals(expected, Set.copyOf(included), "The product must contain every private runtime jar");
        assertEquals(expected.size(), included.size(), "No duplicate packaged runtime jars");
    }

    private static ObjectNode receiptFixture() {
        var fixture = new ObjectMapper().createObjectNode();
        fixture.put("artifact", "io.github.carstenartur:regelsuche-optimization-sdk:1.2.3-SNAPSHOT")
            .put("version", "1.2.3-SNAPSHOT").put("distribution", "commit-pinned source build")
            .put("sourceRepository", "https://github.com/carstenartur/Regelsuche")
            .put("sourceRevision", "0".repeat(40)).put("sourceTree", "1".repeat(40))
            .put("javaCompiler", "Temurin 25.0.5+8").put("buildOutputTimestamp", "2026-01-01T00:00:00Z")
            .put("jarSha256", "0".repeat(64));
        var artifacts = fixture.putArray("artifacts");
        var poms = fixture.putObject("pomSha256");
        poms.put("regelsuche-parent", "1".repeat(64));
        for (String id : List.of("regelsuche-core", "regelsuche-egraph", "regelsuche-search", "regelsuche-validation",
                "regelsuche-math-algorithms", "regelsuche-measurement-core", "regelsuche-optimization-sdk")) {
            artifacts.addObject().put("artifactId", id).put("sha256", "0".repeat(64));
            poms.put(id, "1".repeat(64));
        }
        return fixture;
    }
}
