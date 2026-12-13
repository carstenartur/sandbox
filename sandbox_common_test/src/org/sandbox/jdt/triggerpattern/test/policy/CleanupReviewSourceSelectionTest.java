/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.triggerpattern.test.policy;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;

import javax.tools.ToolProvider;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Real Git, shell and Java selection; only the Docker process boundary is substituted. */
@EnabledOnOs(OS.LINUX)
class CleanupReviewSourceSelectionTest {
    @TempDir Path temporary;

    @Test
    void selectorCompilesWithStrictJava25Warnings() {
        var compiler = ToolProvider.getSystemJavaCompiler();
        assertNotNull(compiler);
        assertEquals(0, compiler.run(null, null, null, "--release", "25", "-Xlint:all", "-Werror",
                "-classpath", temporary.toString(),
                "-d", temporary.toString(), root().resolve(".github/actions/cleanup-review/SelectCleanupSources.java").toString()));
    }

    @ParameterizedTest
    @CsvSource({ "|**||, |generated/||, false", "||, ||, true" })
    void emptyPatternAlternativesFollowTheEclipseDecoder(String including, String excluding, boolean keepGenerated) throws Exception {
        Fixture fixture = fixture("<classpathentry kind='src' path='' including='" + including
                + "' excluding='" + excluding + "'/>", "Root.java", "generated/Fixture.java");
        Run run = run(fixture);
        assertEquals(0, run.exit(), run.log());
        assertEquals(keepGenerated ? List.of("Root.java", "generated/Fixture.java") : List.of("Root.java"), selected(fixture));
    }

    @ParameterizedTest
    @ValueSource(strings = { "implicit", "explicit", "source-specific", "project" })
    void projectSourceRootHonorsOutputLocationsWithoutExcludingTheWholeProject(String mode) throws Exception {
        String entries = "<classpathentry kind='src' path=''"
                + (mode.equals("source-specific") ? " output='classes'" : "") + "/>";
        if (mode.equals("explicit")) entries += "<classpathentry kind='output' path='classes'/>";
        if (mode.equals("project")) entries += "<classpathentry kind='output' path=''/>";
        Fixture fixture = fixture(entries, "Root.java", "bin/Fixture.java", "classes/Fixture.java");
        Run run = run(fixture);
        assertEquals(0, run.exit(), run.log());
        List<String> expected = switch (mode) {
            case "implicit" -> List.of("Root.java", "classes/Fixture.java");
            case "explicit" -> List.of("Root.java", "bin/Fixture.java");
            case "source-specific" -> List.of("Root.java");
            default -> List.of("Root.java", "bin/Fixture.java", "classes/Fixture.java");
        };
        assertEquals(expected, selected(fixture));
    }

    @Test
    void separateSourceRootRemainsIndependentOfTheProjectRootsOutputExclusion() throws Exception {
        Fixture fixture = fixture("<classpathentry kind='src' path='' excluding='bin/'/>"
                + "<classpathentry kind='src' path='bin/generated'/><classpathentry kind='output' path='bin'/>",
                "Root.java", "bin/generated/Real.java", "bin/Fixture.java");
        Run run = run(fixture);
        assertEquals(0, run.exit(), run.log());
        assertEquals(List.of("Root.java", "bin/generated/Real.java"), selected(fixture));
    }

    @Test
    void sourceIsCleanedWhileAnExcludedJavaResourceRemainsByteIdentical() throws Exception {
        Fixture fixture = fixture("<classpathentry kind=\"src\" path=\"src/test/java\"/>"
                + "<classpathentry kind=\"src\" path=\"src/test/resources\" excluding=\"**\"/>",
                "src/test/java/Real.java", "src/test/resources/probe/Probe.java", "src/test/resources/probe/Line\nBreak.java");
        byte[] resource = Files.readAllBytes(fixture.project().resolve("src/test/resources/probe/Probe.java"));
        Run run = run(fixture);
        assertEquals(0, run.exit(), run.log());
        assertEquals(List.of("src/test/java/Real.java"), selected(fixture));
        assertTrue(Files.readString(fixture.project().resolve("src/test/java/Real.java"), StandardCharsets.UTF_8).contains("// cleaned"));
        assertArrayEquals(resource, Files.readAllBytes(fixture.project().resolve("src/test/resources/probe/Probe.java")));
        String excluded = Files.readString(fixture.output().resolve("excluded-resources.txt"), StandardCharsets.UTF_8);
        assertTrue(excluded.contains("src/test/resources/probe/Probe.java"), excluded);
        assertTrue(excluded.contains("src/test/resources/probe/Line\\nBreak.java"), excluded);
        String summary = Files.readString(fixture.output().resolve("summary.md"), StandardCharsets.UTF_8);
        assertTrue(summary.contains("excluded from the Eclipse source model"), summary);
        assertTrue(summary.contains("src/test/resources/probe/Probe.java"), summary);
        assertTrue(Files.readString(fixture.output().resolve("suggestions.patch"), StandardCharsets.UTF_8).contains("// cleaned"));
    }

    @Test
    void inclusionExclusionAndSegmentBoundariesMatchLocalSourceEntries() throws Exception {
        Fixture fixture = fixture("<classpathentry kind=\"src\" path=\"src\" "
                + "including=\"Root.java|p/**/Use?.java\" excluding=\"p/private/|**/UseX.java\"/>",
                "src/Root.java", "src/p/UseA.java", "src/p/nested/UseB.java", "src/p/UseX.java",
                "src/p/private/UseC.java", "src/Other.java", "src-extra/Root.java");
        Run run = run(fixture);
        assertEquals(0, run.exit(), run.log());
        assertEquals(List.of("src/Root.java", "src/p/UseA.java", "src/p/nested/UseB.java"), selected(fixture));
    }

    @Test
    void projectRootAndNestedRootsHonorTheirOwnPatterns() throws Exception {
        Fixture fixture = fixture("<classpathentry kind=\"src\" path=\"\" excluding=\"nested/|resources/\"/>"
                + "<classpathentry kind=\"src\" path=\"nested\" including=\"Keep.java\"/>",
                "Root.java", "nested/Keep.java", "nested/Drop.java", "resources/Probe.java");
        Run run = run(fixture);
        assertEquals(0, run.exit(), run.log());
        assertEquals(List.of("Root.java", "nested/Keep.java"), selected(fixture));
    }

    @Test
    void resourceOnlyChangeIsReportedWithoutInvokingCleanup() throws Exception {
        Fixture fixture = fixture("<classpathentry kind=\"src\" path=\"src\" excluding=\"**\"/>", "src/Probe.java");
        Run run = run(fixture);
        assertEquals(0, run.exit(), run.log());
        assertFalse(Files.exists(fixture.calls()), "Empty selection must not become a whole-project cleanup");
        assertTrue(Files.readString(fixture.output().resolve("summary.md"), StandardCharsets.UTF_8).contains("no-source-input"));
        assertTrue(Files.readString(fixture.output().resolve("excluded-resources.txt"), StandardCharsets.UTF_8).contains("src/Probe.java"));
        String outputs = Files.readString(fixture.output().resolveSibling("action-output"), StandardCharsets.UTF_8);
        assertTrue(outputs.contains("analysis_status=no-source-input"), outputs);
        assertTrue(outputs.contains("has_changes=false"), outputs);
        assertFalse(outputs.contains("has_changes=true"), "No publisher input may be manufactured");
        assertTrue(outputs.contains("project_count=0"), outputs);
        assertTrue(outputs.contains("excluded_source_file_count=1"), outputs);
        String action = Files.readString(root().resolve(".github/actions/cleanup-review/action.yml"), StandardCharsets.UTF_8);
        assertTrue(action.contains("steps.cleanup.outputs.excluded_source_file_count != '0'"),
                "A resource-only selection must retain its evidence even without a patch");
    }

    @ParameterizedTest
    @ValueSource(strings = {"<classpath>", "<!DOCTYPE classpath SYSTEM 'file:///unavailable'><classpath/>",
            "<classpath><classpathentry kind='src' path='../other'/></classpath>",
            "<classpath><classpathentry kind='src' path='/absolute'/></classpath>",
            "<classpath><classpathentry kind='src'/></classpath>",
            "<classpath><classpathentry kind='src' path='src' excluding='../outside'/></classpath>"})
    void invalidOrUnsupportedMetadataFailsBeforeDocker(String classpath) throws Exception {
        Fixture fixture = fixture("<classpathentry kind=\"src\" path=\"src\"/>", "src/Real.java");
        Files.writeString(fixture.project().resolve(".classpath"), classpath, StandardCharsets.UTF_8);
        commit(fixture.repository(), "metadata");
        Run run = run(fixture);
        assertNotEquals(0, run.exit(), run.log());
        assertFalse(Files.exists(fixture.calls()), run.log());
        assertFalse(Files.readString(fixture.project().resolve("src/Real.java"), StandardCharsets.UTF_8).contains("// cleaned"));
    }

    @Test
    void linkedResourcesFailClosedInsteadOfBeingSilentlyMisclassified() throws Exception {
        Fixture fixture = fixture("<classpathentry kind=\"src\" path=\"src\"/>", "src/Real.java");
        Path project = fixture.project().resolve(".project");
        Files.writeString(project,
				Files.readString(project).replace("</projectDescription>",
						"<linkedResources><link><name>linked</name><type>2</type><location>/elsewhere</location>"
								+ "</link></linkedResources></projectDescription>"),
				StandardCharsets.UTF_8);
        commit(fixture.repository(), "linked source");
        Run run = run(fixture);
        assertNotEquals(0, run.exit(), run.log());
        assertTrue(run.log().contains("Linked"), run.log());
        assertFalse(Files.exists(fixture.calls()));
    }

    @Test
    void missingClasspathFailsBeforeDocker() throws Exception {
        Fixture fixture = fixture("<classpathentry kind=\"src\" path=\"src\"/>", "src/Real.java");
        Files.delete(fixture.project().resolve(".classpath"));
        git(fixture.repository(), "add", "-u");
        git(fixture.repository(), "commit", "-qm", "missing metadata");
        Run run = run(fixture);
        assertNotEquals(0, run.exit(), run.log());
        assertFalse(Files.exists(fixture.calls()));
    }

    @Test
    void externalDtdCannotSupplyOtherwiseValidSourceMetadata() throws Exception {
        Fixture fixture = fixture("<classpathentry kind=\"src\" path=\"src\"/>", "src/Real.java");
        Path dtd = Files.writeString(temporary.resolve("external.dtd"), "<!ENTITY source 'src'>", StandardCharsets.UTF_8);
        Files.writeString(fixture.project().resolve(".classpath"),
				("<!DOCTYPE classpath SYSTEM '" + dtd.toUri()
						+ "'><classpath><classpathentry kind='src' path='&source;'/></classpath>"),
				StandardCharsets.UTF_8);
        commit(fixture.repository(), "external entity");
        Run run = run(fixture);
        assertNotEquals(0, run.exit(), run.log());
        assertTrue(run.log().contains("DOCTYPE is disallowed"), run.log());
        assertFalse(Files.exists(fixture.calls()));
    }

    @Test
    void projectModeCannotBypassTheSourceSelection() throws Exception {
        Fixture fixture = fixture("<classpathentry kind=\"src\" path=\"src\"/>", "src/Real.java");
        Run run = run(fixture, "--source-mode", "project");
        assertNotEquals(0, run.exit());
        assertTrue(run.log().contains("requires source-mode changed"), run.log());
        assertFalse(Files.exists(fixture.calls()));
    }

    private Fixture fixture(String entries, String... paths) throws Exception {
        Path repository = Files.createDirectory(temporary.resolve("consumer"));
        Path project = Files.createDirectory(repository.resolve("project with spaces"));
        Files.writeString(project.resolve(".project"),
				("<projectDescription><name>fixture</name><natures>"
						+ "<nature>org.eclipse.jdt.core.javanature</nature></natures></projectDescription>"),
				StandardCharsets.UTF_8);
        Files.writeString(project.resolve(".classpath"), ("<classpath>" + entries + "</classpath>"),
				StandardCharsets.UTF_8);
        for (String path : paths) {
            Path file = project.resolve(path);
            Files.createDirectories(file.getParent());
            Files.writeString(file, "class Fixture {}\n", StandardCharsets.UTF_8);
        }
        git(repository, "init", "-q");
        git(repository, "config", "user.name", "Source selection fixture");
        git(repository, "config", "user.email", "test@example.invalid");
        commit(repository, "base");
        String base = git(repository, "rev-parse", "HEAD").strip();
        for (String path : paths) Files.writeString(project.resolve(path), "class Fixture {} // PR change\n", StandardCharsets.UTF_8);
        commit(repository, "head");
        Path calls = temporary.resolve("docker-inputs");
        Path docker = Files.writeString(temporary.resolve("docker"), """
				#!/usr/bin/env bash
				set -euo pipefail
				if [[ $1 == image ]]; then echo 'fixture@sha256:identity'; fi
				[[ $1 == run ]] || exit 0
				while (($#)); do
				  if [[ $1 == --source ]]; then
				    printf '%s\\0' "$2" >> "$DOCKER_INPUTS"
				    printf '\\n// cleaned\\n' >> "$CONSUMER_ROOT/${2#/workspace/}"
				    shift
				  fi
				  shift
				done
				""", StandardCharsets.UTF_8);
        assertTrue(docker.toFile().setExecutable(true));
        return new Fixture(repository, project, temporary.resolve("evidence"), calls, docker, base);
    }

    private Run run(Fixture fixture, String... options) throws Exception {
        List<String> command = new ArrayList<>(List.of("bash", root()
                .resolve(".github/actions/cleanup-review/run-cleanup-review.sh").toString(),
                "--base-sha", fixture.base(), "--head-sha", "HEAD", "--image", "fixture",
                "--java-home", System.getProperty("java.home"), "--classpath-filter", "true",
                "--output-dir", fixture.output().toString()));
        command.addAll(List.of(options));
        ProcessBuilder builder = new ProcessBuilder(command).directory(fixture.repository().toFile());
        builder.environment().put("DOCKER_BIN", fixture.docker().toString());
        builder.environment().put("DOCKER_INPUTS", fixture.calls().toString());
        builder.environment().put("CONSUMER_ROOT", fixture.repository().toString());
        builder.environment().put("GITHUB_OUTPUT", fixture.output().resolveSibling("action-output").toString());
        Path log = temporary.resolve("adapter.log");
        Process process = builder.redirectErrorStream(true).redirectOutput(log.toFile()).start();
        try {
            assertTrue(process.waitFor(30, TimeUnit.SECONDS), "Source selection adapter timed out:\n" + Files.readString(log, StandardCharsets.UTF_8));
            return new Run(process.exitValue(), Files.readString(log, StandardCharsets.UTF_8));
        } finally {
            process.descendants().forEach(ProcessHandle::destroyForcibly);
            if (process.isAlive()) process.destroyForcibly();
        }
    }

    private List<String> selected(Fixture fixture) throws Exception {
        return Arrays.stream(Files.readString(fixture.calls(), StandardCharsets.UTF_8).split("\0"))
                .map(path -> path.substring("/workspace/project with spaces/".length())).sorted().toList();
    }

    private static Path root() {
        for (Path root = Path.of("").toAbsolutePath(); root != null; root = root.getParent()) {
            if (Files.isRegularFile(root.resolve(".github/actions/cleanup-review/action.yml"))) return root;
        }
        throw new IllegalStateException("Cannot find the cleanup review action");
    }

    private void commit(Path repository, String message) throws Exception {
        git(repository, "add", ".");
        git(repository, "commit", "-qm", message);
    }

    private String git(Path repository, String... args) throws Exception {
        List<String> command = new ArrayList<>(List.of("git", "-c", "core.autocrlf=false"));
        command.addAll(List.of(args));
        Process process = new ProcessBuilder(command).directory(repository.toFile()).redirectErrorStream(true).start();
        String output = new String(process.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(process.waitFor(20, TimeUnit.SECONDS));
        assertEquals(0, process.exitValue(), output);
        return output;
    }

    private record Fixture(Path repository, Path project, Path output, Path calls, Path docker, String base) {}
    private record Run(int exit, String log) {}
}
