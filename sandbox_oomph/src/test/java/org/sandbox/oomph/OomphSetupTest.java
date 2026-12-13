/* SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.oomph;

import static org.junit.jupiter.api.Assertions.*;

import java.io.File;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.TimeUnit;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;
import java.util.stream.Collectors;

import javax.tools.ToolProvider;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

class OomphSetupTest {
    // SHA-512 of the actual SDK archive, independently matched against Eclipse's publisher checksum.
    // Published in R-4.42-202611252300/eclipse-4.42-checksums; checked for the 2026-12 upgrade.
    private static final String SDK_SHA512 =
            "2a0dc998b9c9a01582e1ca7f605d01947594cd8a5d2efa751186a2c6c8a7366b08c200d1d4099c01ed447b95e0b92f1ce35ac58f104592d2d7576944cb495708";

    private final Path module = Path.of("").toAbsolutePath();
    private final Path root = module.getParent();

    @Test
    void catalogIdentityAndRuntimeFeatureCoverage() throws Exception {
        var project = xml(module.resolve("sandboxproject.setup"));
        assertEquals("sandbox", project.getDocumentElement().getAttribute("name"));
        assertEquals("main", ((Element) project.getElementsByTagName("stream").item(0)).getAttribute("name"));
        assertTrue(project.getElementsByTagName("setupTask").getLength() > 0);
        assertFalse(Files.readString(module.resolve("sandboxproject.setup"), StandardCharsets.UTF_8).contains("dialog_settings.xml"),
                "Setup must not replace user-owned workbench state");
        var product = xml(root.resolve("sandbox_product/sandbox.product"));
        var launch = xml(root.resolve("sandbox_product/sandbox.product.launch"));
        Set<String> expected = new TreeSet<>();
        var features = product.getElementsByTagName("feature");
        for (int i = 0; i < features.getLength(); i++) {
            expected.add(((Element) features.item(i)).getAttribute("id"));
        }
        Set<String> actual = new TreeSet<>();
        var sets = launch.getElementsByTagName("setAttribute");
        for (int i = 0; i < sets.getLength(); i++) {
            var set = (Element) sets.item(i);
            if (set.getAttribute("key").equals("selected_features")) {
                var entries = set.getElementsByTagName("setEntry");
                for (int j = 0; j < entries.getLength(); j++) {
                    actual.add(((Element) entries.item(j)).getAttribute("value").split(":")[0]);
                }
            }
        }
        assertEquals(expected, actual, "Every product feature must be available in the development launch");
        var configuration = xml(module.resolve("sandbox-installer.setup"));
        assertEquals(1, configuration.getElementsByTagName("installation").getLength());
        assertEquals(1, configuration.getElementsByTagName("workspace").getLength());
        assertEquals(0, configuration.getElementsByTagName("setupTask").getLength());
    }

    @Test
    void sdkPinRejectsReplacingArchiveAndPublisherTogether() {
        String replacement = "0".repeat(128);
        assertThrows(AssertionError.class, () -> verifySdkDigest(replacement, replacement));
    }

    @Test
    void sdkPinAcceptsOnlyTheVerifiedReleaseAndMatchingPublisher() {
        assertTrue(SDK_SHA512.matches("[0-9a-f]{128}"), "The release pin must be a complete SHA-512 digest");
        assertDoesNotThrow(() -> verifySdkDigest(SDK_SHA512, SDK_SHA512));
        for (String invalid : List.of("0".repeat(128), "", SDK_SHA512.substring(1))) {
            assertThrows(AssertionError.class, () -> verifySdkDigest(invalid, SDK_SHA512));
            assertThrows(AssertionError.class, () -> verifySdkDigest(SDK_SHA512, invalid));
        }
    }

    private static void verifySdkDigest(String actual, String publisher) {
        assertEquals(SDK_SHA512, actual, "SDK archive must match the checked-in Eclipse 4.42 pin");
        assertEquals(SDK_SHA512, publisher, "Publisher checksum must match the checked-in Eclipse 4.42 pin");
    }

    @Test
    @EnabledIfSystemProperty(named = "sandbox.oomph.pinned", matches = "true")
    void provisionPinnedJdtWorkspace() throws Exception {
        Path run = createFreshRuntime(Path.of(System.getProperty("sandbox.oomph.pinned.runtime")).toAbsolutePath());
        Path jdk21 = Path.of(System.getProperty("sandbox.oomph.jdk21")).toRealPath();
        assertTrue(Files.isRegularFile(jdk21.resolve("lib/ct.sym")), "A complete workspace JDK 21 is required");
        String sdk = "eclipse-SDK-4.40-linux-gtk-x86_64.tar.gz";
        String release = "https://download.eclipse.org/eclipse/downloads/drops4/R-4.40-202606010713/";
        Path archive = run.resolve(sdk);
        Path sums = run.resolve("sdk-checksums.txt");
        download(release + sdk, archive);
        download(release + "eclipse-4.40-checksums", sums);
        String expected = "f8c6853fef69d4feed988bb5a36b7d6479768daee0e9ca6732fdd0d1e9ec07fbcd03471b5c007d693ccabbef151d5a1f3908f60c02cfecac7645e4c8671750b3";
        assertTrue(Files.readAllLines(sums, StandardCharsets.UTF_8).contains(expected + " *" + sdk), "Publisher SDK checksum");
        var digest = java.security.MessageDigest.getInstance("SHA-512");
        try (var input = new java.security.DigestInputStream(Files.newInputStream(archive), digest)) {
            input.transferTo(java.io.OutputStream.nullOutputStream());
        }
        assertEquals(expected, java.util.HexFormat.of().formatHex(digest.digest()), "Downloaded R4_40 SDK");
        process(run.resolve("extract.log"), run, List.of("tar", "--no-same-owner", "-xzf", archive.toString()));
        Path eclipse = run.resolve("eclipse");
        var director = eclipseCommand(eclipse);
        director.addAll(List.of("-nosplash", "-application", "org.eclipse.equinox.p2.director", "-repository",
                "https://download.eclipse.org/releases/2026-06/", "-installIU", "org.eclipse.oomph.setup.sdk.feature.group"));
        process(run.resolve("provision.log"), run, director);
        installPinnedProbe(eclipse, run);
        var command = eclipseCommand(eclipse);
        command.addAll(List.of("-nosplash", "-consoleLog", "-clean", "-application", "org.sandbox.oomph.pinned.run",
                "-data", run.resolve("workspace").toString(), "-vmargs", "-Doomph.setup.skip=true",
                "-Doomph.setup.questionnaire.skip=true", "-Doomph.p2.additional.pools=false",
                "-Dsandbox.oomph.root=" + root, "-Dsandbox.oomph.run=" + run, "-Dsandbox.oomph.jdk21=" + jdk21));
        Path restart = run.resolve("pinned-workspace.restart");
        for (int attempt = 0; attempt < 3; attempt++) {
            Files.deleteIfExists(restart);
            process(run.resolve("pinned-workspace-" + attempt + ".log"), run, command);
            if (!Files.exists(restart)) {
                break;
            }
        }
        assertFalse(Files.exists(restart), "The pinned Oomph setup still requires a restart");
        Properties actual = new Properties();
        Properties expectedPins = new Properties();
        try (var reader = Files.newBufferedReader(run.resolve("workspace/.sandbox-jdt-migration-qa-pins.env"), StandardCharsets.UTF_8)) {
            actual.load(reader);
        }
        try (var reader = Files.newBufferedReader(root.resolve("qa/upstream-jdt/pins.env"), StandardCharsets.UTF_8)) {
            expectedPins.load(reader);
        }
        assertEquals(expectedPins, actual);
    }

    @Test
    @EnabledIfSystemProperty(named = "sandbox.oomph.pinned.cleanup", matches = "true")
    void installedStatusCheckReturnsChangesAndReleasesThePinnedWorkspace() throws Exception {
        runInstalledCleanup("platform-status", "", "cleanup-check", 2,
                "org.eclipse.jdt.ui/ui/org/eclipse/jdt/internal/ui/text/java/ProposalSorterHandle.java");
    }

    @Test
    @EnabledIfSystemProperty(named = "sandbox.oomph.pinned.cleanup", matches = "true")
    void installedEncodingChecksReleaseThePinnedWorkspace() throws Exception {
        for (String policy : List.of("encoding-keep", "encoding-utf8")) {
            runInstalledCleanup(policy, policy, "cleanup-check", 2,
                    "org.eclipse.jdt.ui/ui/org/eclipse/jdt/internal/ui/compare/JavaCompareUtilities.java");
            runInstalledCleanup(policy, policy, "reader", 2,
                    "org.eclipse.jdt.ui/ui/org/eclipse/jdt/internal/ui/preferences/formatter/FormatterProfileStore.java");
            runInstalledCleanup(policy, policy, "controls", 0,
                    "org.eclipse.jdt.ui/core extension/org/eclipse/jdt/internal/corext/util/History.java",
                    "org.eclipse.jdt.ui/ui/org/eclipse/jdt/internal/ui/text/spelling/engine/AbstractSpellDictionary.java");
        }
    }

    @Test
    @EnabledIfSystemProperty(named = "sandbox.oomph.pinned.cleanup", matches = "true")
    void installedJUnitCheckReleasesThePinnedWorkspace() throws Exception {
        runInstalledCleanup("junit4-to-jupiter", "junit", "cleanup-check", 2,
                "org.eclipse.jdt.ui.tests/ui/org/eclipse/jdt/ui/tests/core/StringsTest.java");
    }

    private void runInstalledCleanup(String config, String outputDirectory, String stem, int expectedExit,
            String... sources) throws Exception {
        Path run = Path.of(System.getProperty("sandbox.oomph.pinned.runtime")).toRealPath();
        Path product = Path.of(System.getProperty("sandbox.oomph.pinned.product")).toRealPath();
        Path evidence = Files.createDirectories(root.resolve("target/pinned-status-evidence").resolve(outputDirectory));
        Path report = evidence.resolve(stem.equals("cleanup-check") ? "cleanup-check-report.json" : stem + ".json");
        Path patch = evidence.resolve(stem + ".patch");
        Path log = evidence.resolve(stem + ".log");
        Files.deleteIfExists(report);
        Files.deleteIfExists(patch);
        var command = new ArrayList<>(List.of(product.toString(), "--launcher.suppressErrors", "--launcher.appendVmargs", "-nosplash", "-consoleLog",
                "-data", run.resolve("workspace").toString(), "-application", "org.sandbox.jdt.core.JavaCleanup",
                "--mode", "check", "--config", root.resolve("qa/upstream-jdt/" + config + ".properties").toString(),
                "--report", report.toString(), "--patch", patch.toString()));
        for (String source : sources) command.add(run.resolve("eclipse.jdt.ui").resolve(source).toRealPath().toString());
        command.addAll(List.of("-vmargs", "-Dsandbox.cleanup.awaitWorkspaceJobs=true"));
        // A completed report precedes framework shutdown. The next launch requires an actual process exit.
        process(log, root, command, expectedExit, Duration.ofMinutes(5));
        verifyWorkbenchLog(log);
        assertTrue(Files.size(report) > 0);
        assertEquals(expectedExit == 2, Files.size(patch) > 0, () -> "Unexpected patch size at " + patch);
    }

    private void installPinnedProbe(Path eclipse, Path run) throws Exception {
        Path classes = Files.createDirectories(run.resolve("pinned-probe-classes"));
        compileProbe(eclipse, classes, "PinnedWorkspaceProbe.java");
        Manifest manifest = new Manifest();
        Attributes attributes = manifest.getMainAttributes();
        attributes.putValue("Manifest-Version", "1.0");
        attributes.putValue("Bundle-ManifestVersion", "2");
        attributes.putValue("Bundle-SymbolicName", "org.sandbox.oomph.pinned;singleton:=true");
        attributes.putValue("Bundle-Version", "1.0.0");
        attributes.putValue("Bundle-RequiredExecutionEnvironment", "JavaSE-25");
        attributes.putValue("Require-Bundle", String.join(",", List.of("org.eclipse.core.runtime",
                "org.eclipse.core.resources", "org.eclipse.ui", "org.eclipse.equinox.app",
                "org.eclipse.equinox.p2.metadata", "org.eclipse.equinox.p2.core", "org.eclipse.equinox.p2.director.app",
                "org.eclipse.oomph.p2.core", "org.eclipse.emf.common", "org.eclipse.emf.ecore",
                "org.eclipse.oomph.base", "org.eclipse.oomph.util", "org.eclipse.oomph.ui", "org.eclipse.oomph.setup",
                "org.eclipse.oomph.setup.core", "org.eclipse.oomph.setup.git", "org.eclipse.oomph.setup.projects", "org.eclipse.pde.core", "org.eclipse.jdt.core")));
        Path dropins = Files.createDirectories(eclipse.resolve("dropins"));
        try (var jar = new JarOutputStream(Files.newOutputStream(dropins.resolve("org.sandbox.oomph.pinned.jar")), manifest)) {
            writeProbeBundle(jar, classes, "<plugin><extension point=\"org.eclipse.core.runtime.applications\" id=\"run\">"
                    + "<application><run class=\"org.sandbox.oomph.probe.PinnedWorkspaceProbe\"/></application></extension></plugin>");
        }
    }

    @Test
    @EnabledIfSystemProperty(named = "oomph.integration", matches = "true")
    void officialCatalogFreshWorkspaceAndManualUpdate() throws Exception {
        Path run = createFreshRuntime(module.resolve("target/oomph-runtime"));
        Path eclipse = run.resolve("eclipse");
        if (!Files.isRegularFile(eclipse.resolve("eclipse"))) {
            Path archive = run.resolve("sdk.tar.gz");
            download("https://download.eclipse.org/eclipse/downloads/drops4/R-4.42-202611252300/"
                    + "eclipse-SDK-4.42-linux-gtk-x86_64.tar.gz", archive);
            Path checksums = run.resolve("sdk-checksums.txt");
            download("https://download.eclipse.org/eclipse/downloads/drops4/R-4.42-202611252300/eclipse-4.42-checksums",
                    checksums);
            String expected = Files.readAllLines(checksums, StandardCharsets.UTF_8).stream()
                    .filter(line -> line.endsWith("eclipse-SDK-4.42-linux-gtk-x86_64.tar.gz"))
                    .findFirst().orElseThrow().split("\\s+")[0];
            var digest = java.security.MessageDigest.getInstance("SHA-512");
            try (var in = new java.security.DigestInputStream(Files.newInputStream(archive), digest)) {
                in.transferTo(java.io.OutputStream.nullOutputStream());
            }
            String actual = java.util.HexFormat.of().formatHex(digest.digest());
            verifySdkDigest(actual, expected.toLowerCase(java.util.Locale.ROOT));
            // Retain the verified archive identity in the existing Oomph evidence artifact.
            Properties sdk = new Properties();
            sdk.setProperty("archive", "eclipse-SDK-4.42-linux-gtk-x86_64.tar.gz");
            sdk.setProperty("release", "R-4.42-202611252300");
            sdk.setProperty("algorithm", "SHA-512");
            sdk.setProperty("archiveDigest", actual);
            sdk.setProperty("pinnedDigest", SDK_SHA512);
            sdk.setProperty("publisherDigest", expected.toLowerCase(java.util.Locale.ROOT));
            try (var out = Files.newOutputStream(run.resolve("sdk.properties"))) {
                sdk.store(out, "Archive and publisher verified against the checked-in SDK pin");
            }
            process(run.resolve("extract.log"), run, List.of("tar", "--no-same-owner", "-xzf", archive.toString()));
        }
        List<String> units = new ArrayList<>(List.of("org.eclipse.oomph.setup.sdk.feature.group",
                "org.eclipse.oomph.setup.maven.feature.group"));
        var project = xml(module.resolve("sandboxproject.setup"));
        var requirements = project.getElementsByTagName("requirement");
        for (int i = 0; i < requirements.getLength(); i++) {
            units.add(((Element) requirements.item(i)).getAttribute("name"));
        }
        List<String> repositories = new ArrayList<>(List.of("https://download.eclipse.org/oomph/updates/release/latest/"));
        var locations = project.getElementsByTagName("repository");
        for (int i = 0; i < locations.getLength(); i++) {
            repositories.add(((Element) locations.item(i)).getAttribute("url"));
        }
        List<String> director = eclipseCommand(eclipse);
        director.addAll(List.of("-application", "org.eclipse.equinox.p2.director", "-repository",
                String.join(",", repositories), "-installIU", String.join(",", units), "-nosplash"));
        process(run.resolve("provision.log"), run, director);
        installProbe(eclipse, run);
        Path workspace = run.resolve("workspace");
        // Repeated manual setup exercises generated manifests with a warmed
        // PDE model, where a single fresh/update pair can miss stale markers.
        for (int pass = 0; pass < 4; pass++) {
            String phase = pass == 0 ? "fresh" : "update";
            String logPrefix = pass < 2 ? phase : phase + "-repeat-" + pass;
            Properties result = new Properties();
            for (int attempt = 0; attempt < 3; attempt++) {
                List<String> command = setupCommand(eclipse, workspace, phase, attempt);
                String invocation = logPrefix + "-" + attempt;
                result = runSetupInvocation(run, phase, invocation,
                        () -> process(run.resolve(invocation + ".log"), run, command));
                if ("passed".equals(result.getProperty("result"))) {
                    break;
                }
                assertEquals("restart", result.getProperty("result"), result.toString());
            }
            assertEquals("passed", result.getProperty("result"), "Setup must finish after requested IDE restarts: " + result);
            assertTrue(Integer.parseInt(result.getProperty("projects")) >= 70, result.toString());
            assertEquals("target platform for sandbox", result.getProperty("target"));
        }
    }

    @Test
    void rejectsLeftoverInstallationWithoutWorkspace(@TempDir Path temporary) throws Exception {
        Path run = temporary.resolve("runtime");
        Path installation = Files.createDirectories(run.resolve("eclipse"));
        Path executable = Files.writeString(installation.resolve("eclipse"), "old runtime", StandardCharsets.UTF_8);
        assertFalse(Files.exists(run.resolve("workspace/.metadata")));
        assertThrows(AssertionError.class, () -> createFreshRuntime(run));
        assertEquals("old runtime", Files.readString(executable, StandardCharsets.UTF_8), "Do not delete the retained failure evidence");
    }

    @Test
    void freshRuntimeIsCreatedOnceAndRejectsReuse(@TempDir Path temporary) throws Exception {
        Path run = temporary.resolve("runtime");
        assertEquals(run, createFreshRuntime(run));
        assertTrue(Files.isDirectory(run));
        assertThrows(AssertionError.class, () -> createFreshRuntime(run));
    }

    @Test
    void rejectsEarlierPassOrRestartWhenNativeLaunchWritesNoReceipt(@TempDir Path temporary) throws Exception {
        for (String earlier : List.of("passed", "restart")) {
            Path run = Files.createDirectory(temporary.resolve(earlier));
            String previous = "result=" + earlier + "\nsource=previous\n";
            Files.writeString(run.resolve("update.properties"), previous, StandardCharsets.UTF_8);
            assertThrows(AssertionError.class,
                    () -> runSetupInvocation(run, "update", "update-repeat-2-0", () -> {}));
            assertFalse(Files.exists(run.resolve("update.properties")));
            assertEquals(previous, Files.readString(run.resolve("update-repeat-2-0-previous.properties"), StandardCharsets.UTF_8),
                    "Keep the earlier receipt as failure evidence");
        }
    }

    @Test
    void readsOnlyNewReceiptAndRetainsPreviousEvidence(@TempDir Path temporary) throws Exception {
        String previous = "result=passed\nsource=previous\n";
        Files.writeString(temporary.resolve("update.properties"), previous, StandardCharsets.UTF_8);
        Properties result = runSetupInvocation(temporary, "update", "update-repeat-3-0",
                () -> {
                    Files.writeString(temporary.resolve("update.properties"),
							"result=restart\nsource=current\ndeferredStartup.completed=true\n", StandardCharsets.UTF_8);
                    Files.writeString(temporary.resolve("update-repeat-3-0.log"), "Restart requested\n",
							StandardCharsets.UTF_8);
                });
        assertEquals("restart", result.getProperty("result"));
        assertEquals("current", result.getProperty("source"));
        assertTrue(Files.isRegularFile(temporary.resolve("update-repeat-3-0-previous.properties")),
                "The prior receipt must remain available for diagnosing an interrupted update");
        assertEquals(previous, Files.readString(temporary.resolve("update-repeat-3-0-previous.properties"), StandardCharsets.UTF_8));
    }


    @Test
    void rejectsWorkbenchErrorsDespiteSuccessfulNativeReceipt(@TempDir Path temporary) throws Exception {
        for (String result : List.of("passed", "restart")) {
            for (String entry : List.of("!ENTRY org.eclipse.e4.ui.workbench 4 0 2026-10-05 17:56:53.701",
                    "!SUBENTRY 1 org.eclipse.ui 4 0 2026-10-05 17:56:53.701")) {
                Path run = Files.createTempDirectory(temporary, "native-");
                var failure = assertThrows(java.io.IOException.class,
                        () -> runSetupInvocation(run, "update", "update-0", () -> {
                            Files.writeString(run.resolve("update.properties"), "result=" + result + "\n");
                            Files.writeString(run.resolve("update-0.log"), entry + "\n"
                                    + "!MESSAGE No underlying browser available\n!STACK 0\n"
                                    + "org.eclipse.swt.SWTError: No more handles\n");
                        }));
                assertTrue(failure.getMessage().contains(entry));
                assertTrue(failure.getMessage().contains("!MESSAGE No underlying browser available"));
                assertTrue(failure.getMessage().contains("org.eclipse.swt.SWTError: No more handles"));
                assertTrue(Files.isRegularFile(run.resolve("update.properties")),
                        "Keep the receipt and failing native log for diagnosis");
                assertTrue(Files.readString(run.resolve("update-0.log"), StandardCharsets.UTF_8).contains("SWTError"));
            }
        }
    }

    @Test
    void rejectsReceiptWithoutTheInvocationLog(@TempDir Path temporary) throws Exception {
        assertThrows(java.io.IOException.class,
                () -> runSetupInvocation(temporary, "fresh", "fresh-0",
                        () -> Files.writeString(temporary.resolve("fresh.properties"), "result=passed\n")));
    }

    @Test
    void onlyUnpublishedOptionalFlexmarkSourceAttachmentIsNonFatal(@TempDir Path temporary) throws Exception {
        String log = "!SESSION 2026-10-23 00:00:00.000\n"
                + "!ENTRY org.eclipse.m2e.core 4 0 2026-10-23 00:00:00.010\n"
                + "!MESSAGE Failed to obtain source for artifact com.vladsch.flexmark:flexmark-util:0.64.8\n"
                + "!STACK 1\n"
                + "org.eclipse.core.runtime.CoreException: Could not resolve artifact "
                + "com.vladsch.flexmark:flexmark-util:jar:sources:0.64.8\n"
                + "\tat org.eclipse.m2e.pde.target.MavenPluginSourcePathLocator.locateSource(MavenPluginSourcePathLocator.java:55)\n"
                + "!SUBENTRY 1 org.eclipse.m2e.core 4 -1 2026-10-23 00:00:00.011\n"
                + "!MESSAGE Could not resolve artifact com.vladsch.flexmark:flexmark-util:jar:sources:0.64.8\n"
                + "!SUBENTRY 2 org.eclipse.m2e.core 4 0 2026-10-23 00:00:00.012\n"
                + "!MESSAGE Missing com.vladsch.flexmark:flexmark-util:jar:sources:0.64.8\n";
        Path file = Files.writeString(temporary.resolve("optional-source.log"), log, StandardCharsets.UTF_8);
        assertDoesNotThrow(() -> verifyWorkbenchLog(file));
        Files.writeString(file, (log + "!ENTRY org.eclipse.pde.core 4 0 2026-10-23 00:00:00.020\n"
				+ "!MESSAGE Classpath update failed\n"), StandardCharsets.UTF_8);
        assertTrue(assertThrows(java.io.IOException.class, () -> verifyWorkbenchLog(file))
                .getMessage().contains("Classpath update failed"));
        Files.writeString(file, log.replace("flexmark-util:jar:sources:0.64.8", "flexmark-util:jar:sources:0.64.6"),
				StandardCharsets.UTF_8);
        assertThrows(java.io.IOException.class, () -> verifyWorkbenchLog(file));
        Files.writeString(file, log.replace("locateSource(MavenPluginSourcePathLocator.java:55)",
				"unexpectedError(MavenPluginSourcePathLocator.java:55)"), StandardCharsets.UTF_8);
        assertThrows(java.io.IOException.class, () -> verifyWorkbenchLog(file));
    }

    @Test
    void nonErrorWorkbenchMessagesDoNotInvalidateSetup(@TempDir Path temporary) throws Exception {
        Properties result = runSetupInvocation(temporary, "fresh", "fresh-0", () -> {
            Files.writeString(temporary.resolve("fresh.properties"), "result=passed\ndeferredStartup.completed=true\n",
					StandardCharsets.UTF_8);
            Files.writeString(temporary.resolve("fresh-0.log"),
					("!ENTRY org.eclipse.ui 2 0 2026-10-05 17:56:53.701\n" + "!MESSAGE Ordinary warning\n"
							+ "!ENTRY org.eclipse.ui 1 4 2026-10-05 17:56:53.702\n"
							+ "!MESSAGE Informational entry with error-like text or code 4\n"),
					StandardCharsets.UTF_8);
        });
        assertEquals("passed", result.getProperty("result"));
    }

    @Test
    void everySetupLaunchExcludesUnrelatedPoolsWithoutSkippingP2(@TempDir Path temporary) {
        Path eclipse = temporary.resolve("test IDE");
        Path workspace = temporary.resolve("test workspace");
        for (String phase : List.of("fresh", "update")) {
            for (int attempt = 0; attempt < 3; attempt++) {
                List<String> command = setupCommand(eclipse, workspace, phase, attempt);
                int vmargs = command.indexOf("-vmargs");
                assertTrue(vmargs > command.indexOf("-application"));
                int appendVmargs = command.indexOf("--launcher.appendVmargs");
                assertTrue(appendVmargs >= 0 && appendVmargs < vmargs,
                        "Every restart must honor VM settings written by the real EclipseIniTasks");
                assertEquals("org.sandbox.oomph.probe.run", command.get(command.indexOf("-application") + 1));
                assertEquals(workspace.toString(), command.get(command.indexOf("-data") + 1));
                List<String> properties = command.subList(vmargs + 1, command.size()).stream()
                        .filter(value -> value.startsWith("-D")).toList();
                assertEquals(List.of("-Doomph.setup.skip=true", "-Doomph.setup.questionnaire.skip=true",
                        "-Doomph.p2.additional.pools=false",
                        "-Dsandbox.oomph.root=" + root, "-Dsandbox.oomph.phase=" + phase,
                        "-Dsandbox.oomph.attempt=" + attempt,
                        "-Dsandbox.oomph.ref=" + System.getProperty("sandbox.oomph.ref", "main"),
                        "-Dsandbox.oomph.commit=" + System.getProperty("sandbox.oomph.commit", ""),
                        "-Dsandbox.oomph.repository=" + System.getProperty("sandbox.oomph.repository",
                                "https://github.com/carstenartur/sandbox.git")), properties);
            }
        }
    }

    @Test
    void poolIsolationReachesTheChildVmWithoutChangingTheParent(@TempDir Path temporary) throws Exception {
        String property = "oomph.p2.additional.pools";
        String parentValue = System.getProperty(property);
        List<String> launch = setupCommand(temporary.resolve("eclipse"), temporary.resolve("workspace"), "update", 1);
        List<String> command = new ArrayList<>(List.of(
                Path.of(System.getProperty("java.home"), "bin/java").toString(), "-D" + property + "=true"));
        command.addAll(launch.subList(launch.indexOf("-vmargs") + 1, launch.size()));
        command.addAll(List.of("-XshowSettings:properties", "-version"));
        Path log = temporary.resolve("child-vm.log");
        Process child = new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(log.toFile()).start();
        try {
            assertTrue(child.waitFor(10, TimeUnit.SECONDS), "Child JVM must terminate");
            String output = Files.readString(log, StandardCharsets.UTF_8);
            assertEquals(0, child.exitValue(), output);
            assertTrue(java.util.regex.Pattern.compile("(?m)^\\s*oomph\\.p2\\.additional\\.pools = false\\s*$")
                    .matcher(output).find(), output);
            assertEquals(parentValue, System.getProperty(property), "Only the disposable child JVM is isolated");
        } finally {
            if (child.isAlive()) {
                child.destroyForcibly();
                assertTrue(child.waitFor(10, TimeUnit.SECONDS), "Terminated child JVM must exit");
            }
        }
    }

    @Test
    void missingP2RepositoryStillInvalidatesPassAndRestartReceipts(@TempDir Path temporary) throws Exception {
        String entry = "!ENTRY org.eclipse.equinox.p2.artifact.repository 4 1000 2026-10-06 13:00:29.019";
        String log = entry + "\n!MESSAGE No repository found at file:/home/runner/.p2/pool.\n";
        for (String result : List.of("passed", "restart")) {
            Path run = Files.createDirectory(temporary.resolve(result));
            var failure = assertThrows(java.io.IOException.class,
                    () -> runSetupInvocation(run, "update", "update-0", () -> {
                        Files.writeString(run.resolve("update.properties"), "result=" + result + "\n");
                        Files.writeString(run.resolve("update-0.log"), log);
                    }));
            assertTrue(failure.getMessage().contains(entry));
            assertEquals(log, Files.readString(run.resolve("update-0.log"), StandardCharsets.UTF_8));
            assertEquals("result=" + result + "\n", Files.readString(run.resolve("update.properties"), StandardCharsets.UTF_8));
        }
    }

    @FunctionalInterface
    private interface NativeLaunch { void run() throws Exception; }

    @Test
    void passAndRestartRequireCompletedDeferredStartup(@TempDir Path temporary) throws Exception {
        for (String status : List.of("passed", "restart")) {
            for (String completion : List.of("", "deferredStartup.completed=false\n")) {
                Path run = Files.createTempDirectory(temporary, "startup-");
                var failure = assertThrows(AssertionError.class,
                        () -> runSetupInvocation(run, "fresh", "fresh-0", () -> {
                            Files.writeString(run.resolve("fresh.properties"), "result=" + status + "\n" + completion);
                            Files.writeString(run.resolve("fresh-0.log"), "Clean workbench log\n");
                        }));
                assertTrue(failure.getMessage().contains("deferred startup"), failure.getMessage());
            }
        }
    }

    @Test
    void completedDeferredStartupPermitsPassAndRestart(@TempDir Path temporary) throws Exception {
        for (String status : List.of("passed", "restart")) {
            Path run = Files.createTempDirectory(temporary, "startup-");
            Properties result = runSetupInvocation(run, "fresh", "fresh-0", () -> {
                Files.writeString(run.resolve("fresh.properties"),
						("result=" + status + "\ndeferredStartup.completed=true\n"), StandardCharsets.UTF_8);
                Files.writeString(run.resolve("fresh-0.log"), "Clean workbench log\n", StandardCharsets.UTF_8);
            });
            assertEquals(status, result.getProperty("result"));
        }
    }

    private static Properties runSetupInvocation(Path run, String phase, String invocation, NativeLaunch launch)
            throws Exception {
        Path receipt = run.resolve(phase + ".properties");
        if (Files.exists(receipt, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
            Files.move(receipt, run.resolve(invocation + "-previous.properties"));
        }
        launch.run();
        assertTrue(Files.isRegularFile(receipt),
                "Native setup invocation " + invocation + " did not write a new result receipt: " + receipt);
        verifyWorkbenchLog(run.resolve(invocation + ".log"));
        Properties result = new Properties();
        try (var in = Files.newInputStream(receipt)) { result.load(in); }
        assertEquals("true", result.getProperty("deferredStartup.completed"),
                "Native setup must complete deferred startup before reporting pass or restart");
        return result;
    }


    private static void verifyWorkbenchLog(Path log) throws java.io.IOException {
        // Keep the complete diagnostic entry together with its SUBENTRYs.
        // A source-attachment failure must never conceal an unrelated error
        // elsewhere in the same workbench session.
        String content = Files.readString(log, StandardCharsets.UTF_8);
        var errorEntry = java.util.regex.Pattern.compile(
                "(?m)^!(?:ENTRY\\s+\\S+|SUBENTRY\\s+\\d+\\s+\\S+)\\s+4\\s+.*");
        for (String section : content.split("(?m)(?=^!ENTRY |^!SESSION )")) {
            if (!errorEntry.matcher(section).find()) continue;
            if (isUnpublishedFlexmarkSourceAttachment(section)) {
                // flexmark-util 0.64.8 publishes the binary artifact but not
                // the Maven -sources classifier. m2e's optional PDE source
                // locator logs an ERROR despite the compiled classes being
                // available. Do not pretend source attachment succeeded.
                System.err.println("OOMPH_OPTIONAL_SOURCE_UNAVAILABLE: "
                        + "com.vladsch.flexmark:flexmark-util:jar:sources:0.64.8; see " + log);
                continue;
            }
            String excerpt = section.lines().limit(80).collect(Collectors.joining("\n"));
            throw new java.io.IOException("Native Eclipse logged an error: " + excerpt + "; see " + log);
        }
    }

    private static boolean isUnpublishedFlexmarkSourceAttachment(String section) {
        if (!section.startsWith("!ENTRY org.eclipse.m2e.core 4 ")
                || !section.contains("org.eclipse.m2e.pde.target.MavenPluginSourcePathLocator.locateSource")
                || !section.contains("org.eclipse.core.runtime.CoreException: Could not resolve artifact ")
                || section.contains("java.lang.NullPointerException")) {
            return false;
        }
        String id = "com.vladsch.flexmark:flexmark-util";
        String classifier = id + ":jar:sources:0.64.8";
        Set<String> onlyExpectedMessages = Set.of(
                "!MESSAGE Failed to obtain source for artifact " + id + ":0.64.8",
                "!MESSAGE Could not resolve artifact " + classifier,
                "!MESSAGE Missing " + classifier);
        List<String> messages = section.lines().filter(line -> line.startsWith("!MESSAGE ")).toList();
        if (messages.size() != 3 || !onlyExpectedMessages.containsAll(messages)) return false;
        return section.lines().filter(line -> line.startsWith("!SUBENTRY "))
                .allMatch(line -> line.matches("!SUBENTRY \\d+ org\\.eclipse\\.m2e\\.core 4 .*"));
    }

    private static Path createFreshRuntime(Path run) throws Exception {
        assertFalse(Files.exists(run, java.nio.file.LinkOption.NOFOLLOW_LINKS),
                "Acceptance testing requires a fresh runtime and workspace; run Maven clean verify");
        Files.createDirectories(run.getParent());
        return Files.createDirectory(run);
    }

    private void compileProbe(Path eclipse, Path classes, String source, Path... supportSources) throws Exception {
        String classpath;
        try (var files = Files.list(eclipse.resolve("plugins"))) {
            classpath = files.filter(p -> p.toString().endsWith(".jar"))
                    .filter(p -> !p.getFileName().toString().contains(".source_"))
                    .map(Path::toString).collect(Collectors.joining(File.pathSeparator));
        }
        List<String> arguments = new ArrayList<>(List.of(
                "--release", "25", "-sourcepath", "", "-classpath", classpath, "-d", classes.toString(),
                module.resolve("src/test/resources/probe").resolve(source).toString()));
        for (Path supportSource : supportSources) {
            arguments.add(supportSource.toString());
        }
        assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null, arguments.toArray(String[]::new)));
    }

    private void installProbe(Path eclipse, Path run) throws Exception {
        Path classes = Files.createDirectories(run.resolve("probe-classes"));
        compileProbe(eclipse, classes, "SetupProbe.java",
                module.resolve("src/test/java/org/sandbox/oomph/probe/CandidateGitRevision.java"));
        Manifest manifest = new Manifest();
        Attributes a = manifest.getMainAttributes();
        a.putValue("Manifest-Version", "1.0");
        a.putValue("Bundle-ManifestVersion", "2");
        a.putValue("Bundle-SymbolicName", "org.sandbox.oomph.probe;singleton:=true");
        a.putValue("Bundle-Version", "1.0.0");
        a.putValue("Bundle-RequiredExecutionEnvironment", "JavaSE-25");
        a.putValue("Require-Bundle", String.join(",", List.of("org.eclipse.core.runtime", "org.eclipse.core.resources",
                "org.eclipse.ui", "org.eclipse.equinox.app", "org.eclipse.equinox.p2.metadata",
                "org.eclipse.equinox.p2.core", "org.eclipse.equinox.p2.director.app", "org.eclipse.oomph.p2.core", "bcpg",
                "org.eclipse.emf.common", "org.eclipse.emf.ecore",
                "org.eclipse.oomph.base", "org.eclipse.oomph.util", "org.eclipse.oomph.ui", "org.eclipse.oomph.setup",
                "org.eclipse.oomph.setup.core", "org.eclipse.oomph.setup.p2", "org.eclipse.oomph.setup.git", "org.eclipse.oomph.setup.pde",
                "org.eclipse.oomph.setup.ui", "org.eclipse.jface",
                "org.eclipse.oomph.setup.maven", "org.eclipse.oomph.setup.workingsets", "org.eclipse.jdt.core",
                "org.eclipse.jdt.launching", "org.eclipse.pde.core", "org.eclipse.pde.launching",
                "org.eclipse.debug.core", "org.eclipse.jgit", "org.eclipse.m2e.core")));
        Path dropins = Files.createDirectories(eclipse.resolve("dropins"));
        try (var jar = new JarOutputStream(Files.newOutputStream(dropins.resolve("org.sandbox.oomph.probe.jar")), manifest)) {
            writeProbeBundle(jar, classes, "<plugin><extension point=\"org.eclipse.core.runtime.applications\" id=\"run\">"
                    + "<application><run class=\"org.sandbox.oomph.probe.SetupProbe\"/></application>"
                    + "</extension><extension point=\"org.eclipse.oomph.ui.deferredEarlyStart\">"
                    + "<startup class=\"org.sandbox.oomph.probe.SetupProbe$DeferredStartupProbe\"/>"
                    + "</extension></plugin>");
        }
    }

    private static void writeProbeBundle(JarOutputStream jar, Path classes, String plugin) throws Exception {
        jar.putNextEntry(new JarEntry("plugin.xml"));
        jar.write(plugin.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        jar.closeEntry();
        try (var files = Files.walk(classes)) {
            for (Path file : files.filter(Files::isRegularFile).toList()) {
                jar.putNextEntry(new JarEntry(classes.relativize(file).toString().replace(File.separatorChar, '/')));
                Files.copy(file, jar);
                jar.closeEntry();
            }
        }
    }

    private List<String> setupCommand(Path eclipse, Path workspace, String phase, int attempt) {
        // Oomph otherwise adds every registered user bundle pool as an artifact
        // source, including an unused ~/.p2/pool without a repository. This
        // disposable installation must resolve from its declared repositories
        // and own pool, not depend on or repair unrelated contributor caches.
        List<String> command = eclipseCommand(eclipse);
        command.addAll(List.of("--launcher.appendVmargs", "-clean", "-nosplash", "-application", "org.sandbox.oomph.probe.run",
                "-data", workspace.toString(), "-consoleLog", "-vmargs", "-Xmx4g",
                "-Doomph.setup.skip=true", "-Doomph.setup.questionnaire.skip=true",
                "-Doomph.p2.additional.pools=false",
                "-Dsandbox.oomph.root=" + root, "-Dsandbox.oomph.phase=" + phase,
                "-Dsandbox.oomph.attempt=" + attempt,
                "-Dsandbox.oomph.ref=" + System.getProperty("sandbox.oomph.ref", "main"),
                "-Dsandbox.oomph.commit=" + System.getProperty("sandbox.oomph.commit", ""),
                "-Dsandbox.oomph.repository=" + System.getProperty("sandbox.oomph.repository",
                        "https://github.com/carstenartur/sandbox.git")));
        return command;
    }

    private static List<String> eclipseCommand(Path eclipse) {
        return new ArrayList<>(List.of(eclipse.resolve("eclipse").toString(), "--launcher.suppressErrors", "-vm",
                Path.of(System.getProperty("java.home"), "bin/java").toString()));
    }

    private static void process(Path log, Path directory, List<String> command) throws Exception {
        process(log, directory, command, 0, Duration.ofMinutes(35));
    }

    private static void process(Path log, Path directory, List<String> command, int expectedExit, Duration timeout) throws Exception {
        System.out.println("Executing " + command);
        Process process = new ProcessBuilder(command).directory(directory.toFile()).redirectErrorStream(true)
                .redirectOutput(log.toFile()).start();
        try {
            if (!process.waitFor(timeout)) {
                dumpThreads(process, log);
                fail("Timed out: " + log + "\n" + tail(log));
            }
            assertEquals(expectedExit, process.exitValue(), () -> "Unexpected process exit: " + log + "\n" + tail(log));
        } finally {
            if (process.isAlive()) {
                process.descendants().forEach(ProcessHandle::destroyForcibly);
                process.destroyForcibly();
            }
        }
    }

    private static void dumpThreads(Process process, Path log) throws Exception {
        // Equinox can load the JVM into its native launcher or start a separate java process.
        var jvms = process.descendants()
                .filter(child -> child.info().command().map(c -> Path.of(c).getFileName().toString().equals("java")).orElse(false))
                .toList();
        for (var child : jvms.isEmpty() ? List.of(process.toHandle()) : jvms) {
            Path output = log.resolveSibling(log.getFileName() + "-" + child.pid() + "-threads.log");
            Process diagnostic = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin/jcmd").toString(),
                    Long.toString(child.pid()), "Thread.print", "-l")
                    .redirectErrorStream(true).redirectOutput(output.toFile()).start();
            try {
                diagnostic.waitFor(10, TimeUnit.SECONDS);
            } finally {
                if (diagnostic.isAlive()) {
                    diagnostic.destroyForcibly();
                }
            }
        }
    }

    private static String tail(Path log) {
        try {
            var lines = Files.readAllLines(log, StandardCharsets.UTF_8);
            return String.join("\n", lines.subList(Math.max(0, lines.size() - 100), lines.size()));
        } catch (Exception e) {
            return e.toString();
        }
    }

    private static void download(String url, Path destination) throws Exception {
        try (HttpClient client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL)
                .connectTimeout(Duration.ofSeconds(30)).build()) {
            var response = client.send(HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofMinutes(10)).build(),
                    HttpResponse.BodyHandlers.ofFile(destination));
            assertEquals(200, response.statusCode(), url);
        }
    }

    private static Document xml(Path path) throws Exception {
        var factory = DocumentBuilderFactory.newInstance();
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        return factory.newDocumentBuilder().parse(path.toFile());
    }
}
