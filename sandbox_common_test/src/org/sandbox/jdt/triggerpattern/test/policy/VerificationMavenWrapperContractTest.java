/* SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.triggerpattern.test.policy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Keeps the source build and installed replay on the same repository-pinned Maven. */
class VerificationMavenWrapperContractTest {
    private record Invocation(String file, String step, String command) { }

    static Stream<Invocation> invocations() {
        return Stream.of(
                new Invocation("core-module-build.yml", "Build and test all core modules in one reactor",
                        "./mvnw --batch-mode --no-transfer-progress clean verify"),
                new Invocation("codacy.yml", "Build and run Maven analysis", "run: ./mvnw -B -DskipTests package"),
                new Invocation("codeql.yml", "Build with Maven", "run: ./mvnw -B -DskipTests clean package"),
                new Invocation("deploy-snapshot.yml", "Maven distribution build and verification",
                        "xvfb-run --auto-servernum ./mvnw"),
                new Invocation("deploy-release.yml", "Validate requested version and immutable starting state",
                        "current_version=$(./mvnw"),
                new Invocation("deploy-release.yml", "Set and verify stable project version",
                        "./mvnw org.eclipse.tycho:tycho-versions-plugin:"),
                new Invocation("deploy-release.yml", "Maven distribution build and verification",
                        "xvfb-run --auto-servernum ./mvnw"),
                new Invocation("deploy-release.yml", "Verify Maven Central artifacts",
                        "./mvnw -B -ntp -f maven-central/pom.xml"),
                new Invocation("deploy-release.yml", "Sign and publish Maven artifacts",
                        "./mvnw -B -ntp -f maven-central/pom.xml"),
                new Invocation("deploy-release.yml", "Prepare next development iteration pull request",
                        "./mvnw org.eclipse.tycho:tycho-versions-plugin:"),
                new Invocation("recover-release-handoff.yml", "Create missing next-development pull request",
                        "./mvnw org.eclipse.tycho:tycho-versions-plugin:"),
                new Invocation("distribution-smoke.yml", "Maven distribution build and verification",
                        "command=(./mvnw -Pdistribution,cli-dist,swtbot"),
                new Invocation("distribution-smoke.yml", "Verify installed mathematics without a display",
                        "./mvnw -Pdistribution --batch-mode -pl sandbox_distribution_verify"),
                new Invocation("publish-cleanup-image.yml", "Build Eclipse product",
                        "xvfb-run --auto-servernum ./mvnw -e -V --batch-mode"),
                new Invocation("patched-jdt-ui-bundle.yml", "Build the independent stock product",
                        "run: ./mvnw -Pproduct --batch-mode clean package -DskipTests"),
                new Invocation("eclipse-help-screenshots.yml", "Reproduce Eclipse Help screenshots",
                        "          ./mvnw\n"),
                new Invocation("patched-jdt-ui-atomic-help-screenshot.yml", "Reproduce the atomic Cleanup previews",
                        "          ./mvnw\n"),
                new Invocation("patched-jdt-ui-atomic-help-screenshot.yml",
                        "Build, verify and provision the pinned LTK runtime through Maven",
                        "./mvnw -B -ntp -Dsandbox.tycho.linux-only=true"),
                new Invocation("upstream-jdt-migration-qa.yml", "Validate the JDT UI corpus and Maven runner contract",
                        "./mvnw --batch-mode --no-transfer-progress"));
    }

    @ParameterizedTest
    @MethodSource("invocations")
    void verificationUsesTheRepositoryWrapper(Invocation invocation) throws IOException {
        assertPinned(workflow(invocation.file()), invocation);
    }

    @ParameterizedTest
    @MethodSource("invocations")
    void eachVerificationRejectsRunnerMavenAndDisabledValidation(Invocation invocation) throws IOException {
        String original = workflow(invocation.file());
        assertPinned(original, invocation);
        String step = step(original, invocation.step());
        assertThrows(AssertionError.class, () -> assertPinned(original.replace(step,
                step.replace("./mvnw", "mvn")), invocation));
        assertThrows(AssertionError.class, () -> assertPinned(original.replace(step, ""), invocation));
        assertThrows(AssertionError.class, () -> assertPinned(original.replace(step,
                step + "\n          -Dmaven.resolver.validation=off\n"), invocation));
    }

    @ParameterizedTest
    @ValueSource(strings = { "codacy.yml", "codeql.yml", "core-module-build.yml", "distribution-smoke.yml", "publish-cleanup-image.yml",
            "eclipse-help-screenshots.yml", "patched-jdt-ui-atomic-help-screenshot.yml", "patched-jdt-ui-bundle.yml",
            "upstream-jdt-migration-qa.yml", "pr-auto-cleanup.yml", "public-epp-installer.yml", "pde-xml-upstream-corpus.yml" })
    void wrapperChangesTriggerVerification(String file) throws IOException {
        String workflow = workflow(file);
        int pathLists = switch (file) {
            case "distribution-smoke.yml", "patched-jdt-ui-bundle.yml", "public-epp-installer.yml" -> 2;
            default -> 1;
        };
        for (String path : new String[] { "mvnw", "mvnw.cmd", ".mvn/**" }) {
            assertEquals(pathLists, workflow.lines().filter(line -> line.strip().equals("- '" + path + "'")).count(), path);
        }
        if (file.equals("patched-jdt-ui-bundle.yml")) {
            for (String path : new String[] { "pom.xml", ".github/actions/cache-maven-verification/**" }) {
                assertEquals(pathLists, workflow.lines().filter(line -> line.strip().equals("- '" + path + "'")).count(), path);
            }
        }
        if (file.equals("pr-auto-cleanup.yml") || file.equals("public-epp-installer.yml")
                || file.equals("pde-xml-upstream-corpus.yml")) {
            assertEquals(pathLists, workflow.lines().filter(line -> line.strip()
                    .equals("- '.github/actions/cache-maven-verification/**'")).count());
        }
    }

    @ParameterizedTest
    @ValueSource(strings = { "codeql.yml", "codacy.yml" })
    void scannerCachesCanReuseVerifiedBuildsBeforeSdkProvisioning(String file) throws IOException {
        String scanner = workflow(file);
        String restore = step(scanner, "Restore complete Maven dependencies");
        String fallback = step(scanner, "Restore partial Maven dependencies only on a complete-cache miss");
        String producer = repositoryCache(workflow("maven.yml"));
        var key = Pattern.compile("(?m)^[ ]*key: (.+)$").matcher(producer);
        assertTrue(key.find(), "The Maven verification cache must declare its key");
        String producerKey = key.group(1);
        var candidates = (restore + fallback).lines().map(String::strip)
                .map(line -> line.replaceFirst("^(?:key|restore-keys):\\s*", ""))
                .filter(line -> !line.isEmpty() && !line.equals("|")).toList();
        for (String job : new String[] { "build", "oomph" }) {
            String savedKey = producerKey.replace("${{ github.job }}", job);
            assertTrue(candidates.stream().anyMatch(savedKey::startsWith),
                    () -> file + " cannot restore the completed " + job + " dependency cache");
        }
        assertTrue(scanner.indexOf(restore) < scanner.indexOf(step(scanner, "Provision the pinned mathematics SDK")),
                "Restore the dependency archive before the SDK bootstrap needs its Maven plugins");
    }

    @Test
    void scannerDoesNotRepublishCompleteArchivesOrPullRequestCopies() throws IOException {
        String scanner = workflow("codeql.yml");
        assertScannerSaveRetention(scanner);
        for (String guard : new String[] { "github.ref == 'refs/heads/main' && ",
                "steps.complete_maven_cache.outputs.cache-matched-key == '' && " }) {
            assertThrows(AssertionError.class, () -> assertScannerSaveRetention(scanner.replace(guard, "")));
        }
    }

    private static void assertScannerSaveRetention(String scanner) {
        String save = step(scanner, "Save completed Maven dependencies");
        assertEquals("if: github.ref == 'refs/heads/main' && "
                + "steps.complete_maven_cache.outputs.cache-matched-key == '' && "
                + "steps.maven_cache.outputs.cache-hit != 'true'", condition(save));
        assertTrue(save.contains("uses: actions/cache/save@v6"));
        assertTrue(save.contains("path: ~/.m2/repository"));
        assertTrue(save.contains("key: ${{ steps.maven_cache.outputs.cache-primary-key }}"));
        assertTrue(scanner.indexOf(step(scanner, "Build with Maven")) < scanner.indexOf(save));
        assertTrue(scanner.indexOf(save) < scanner.indexOf(step(scanner, "Perform CodeQL Analysis")));
    }

    @ParameterizedTest
    @CsvSource({
            "eclipse-help-screenshots.yml,generate,help_maven_cache,Verify committed screenshots are reproducible",
            "patched-jdt-ui-atomic-help-screenshot.yml,atomic-preview,patched_preview_maven_cache,Verify the canonical atomic preview images",
            "benchmark.yml,swt-before-after,swt_maven_cache,Run complete upstream Linux GTK tests before and after" })
    void nativeRepositoryArchivesAreSavedOnlyAfterSuccessfulMainGates(String file, String jobName,
            String cacheId, String gateName) throws IOException {
        String scope = job(workflow(file), jobName);
        assertNativeRepositorySave(scope, cacheId, gateName);
        assertThrows(AssertionError.class, () -> assertNativeRepositorySave(
                scope.replace("github.ref == 'refs/heads/main' &&", ""), cacheId, gateName));
        assertThrows(AssertionError.class, () -> assertNativeRepositorySave(
                scope.replace("success()", "always()"), cacheId, gateName));
        assertThrows(AssertionError.class, () -> assertNativeRepositorySave(
                scope.replace("key: ${{ steps." + cacheId + ".outputs.cache-primary-key }}", "key: unqualified-copy"),
                cacheId, gateName));
    }

    private static void assertNativeRepositorySave(String scope, String cacheId, String gateName) {
        String restore = repositoryCache(scope);
        assertTrue(restore.contains("uses: actions/cache/restore@v6"));
        assertTrue(restore.contains("id: " + cacheId));
        String save = Stream.of(scope.split("(?m)(?=^[ ]*- (?:name|uses): )"))
                .filter(block -> block.contains("uses: actions/cache/save@v6")).findFirst().orElseThrow();
        assertEquals("if: success() && github.ref == 'refs/heads/main' && steps." + cacheId
                + ".outputs.cache-hit != 'true' && steps." + cacheId + ".outputs.cache-primary-key != ''", condition(save));
        assertTrue(save.contains("path: ~/.m2/repository"));
        assertTrue(save.contains("key: ${{ steps." + cacheId + ".outputs.cache-primary-key }}"));
        assertTrue(save.contains("continue-on-error: true"), "Cache upload must not replace the native gate result");
        String gate = step(scope, gateName);
        assertFalse(gate.contains("continue-on-error: true"));
        assertTrue(scope.indexOf(restore) < scope.indexOf(step(scope, "Provision the pinned mathematics SDK")));
        assertTrue(scope.indexOf(gate) < scope.indexOf(save));
        String upload = Stream.of(scope.split("(?m)(?=^[ ]*- (?:name|uses): )"))
                .filter(block -> block.contains("uses: actions/upload-artifact@")).findFirst().orElseThrow();
        assertTrue(condition(upload).contains("always()"), "Native failure evidence must remain available");
        assertTrue(scope.indexOf(save) < scope.indexOf(upload));
        assertEquals(1, scope.lines().filter(line -> line.strip().startsWith("uses: actions/cache/save@")).count());
    }

    @ParameterizedTest
    @CsvSource({ "patched-jdt-ui-bundle.yml,target-compatibility",
            "publish-cleanup-image.yml,build-and-publish" })
    void setupJavaRepositoryCachesRemainReadOnlyOutsideMain(String file, String jobName) throws IOException {
        String scope = job(workflow(file), jobName);
        assertSetupJavaReadOnly(scope);
        String input = "cache-read-only: ${{ github.ref != 'refs/heads/main' }}";
        assertThrows(AssertionError.class, () -> assertSetupJavaReadOnly(scope.replace(input, "")));
        assertThrows(AssertionError.class, () -> assertSetupJavaReadOnly(scope.replace(
                "github.ref != 'refs/heads/main'", "github.ref == 'refs/heads/main'")));
    }

    private static void assertSetupJavaReadOnly(String scope) {
        String setup = Stream.of(scope.split("(?m)(?=^[ ]*- (?:name|uses): )"))
                .filter(block -> block.contains("uses: actions/setup-java@v6")).findFirst().orElseThrow();
        assertTrue(setup.lines().map(String::strip)
                .anyMatch(line -> line.equals("cache: maven") || line.equals("cache: 'maven'")));
        assertTrue(setup.lines().map(String::strip)
                .anyMatch("cache-read-only: ${{ github.ref != 'refs/heads/main' }}"::equals));
    }

    @Test
    void patchedBundleBuildRestoresVerifiedDependenciesBeforeRunnerMaven() throws IOException {
        String scope = job(workflow("patched-jdt-ui-bundle.yml"), "build");
        assertPatchedBundleRestore(scope);
        String restore = step(scope, "Reuse verified Maven dependencies");
        String build = step(scope, "Build and verify pinned replacement bundle");
        assertThrows(AssertionError.class, () -> assertPatchedBundleRestore(scope.replace(restore, "")));
        assertThrows(AssertionError.class, () -> assertPatchedBundleRestore(
                scope.replace(restore, "").replace(build, build + restore)));
        assertThrows(AssertionError.class, () -> assertPatchedBundleRestore(
                scope.replace("java-version: '25'", "java-version: '25'\n          cache: maven")));
    }

    private static void assertPatchedBundleRestore(String scope) {
        String restore = step(scope, "Reuse verified Maven dependencies");
        assertTrue(restore.contains("uses: ./.github/actions/cache-maven-verification"));
        assertFalse(scope.contains("cache: maven"), "Do not publish a second setup-java Maven archive");
        assertFalse(scope.contains("path: ~/.m2/repository"), "The shared action owns the repository restore");
        assertTrue(scope.indexOf(restore) < scope.indexOf(step(scope, "Use runner Maven")));
        assertTrue(scope.indexOf(restore) < scope.indexOf(step(scope, "Build and verify pinned replacement bundle")));
    }

    @ParameterizedTest
    @ValueSource(strings = { "benchmark.yml", "deploy-snapshot.yml", "distribution-smoke.yml",
            "eclipse-help-screenshots.yml", "jdt-ui-junit4-strict-qa.yml", "pinned-platform-status-preview.yml",
            "patched-jdt-ui-bundle.yml", "pde-xml-upstream-corpus.yml", "upstream-jdt-migration-qa.yml" })
    void restorePrecedesEverySdkBootstrapInTheSameJob(String file) throws IOException {
        int consumers = 0;
        for (String job : workflow(file).split("(?m)^  [a-zA-Z0-9_-]+:\\s*$")) {
            int provision = job.indexOf("/.github/actions/provision-regelsuche\n");
            if (provision < 0) continue;
            String setup = job.substring(0, provision);
            assertTrue(setup.contains("/.github/actions/cache-maven-verification\n"), file);
            assertFalse(setup.contains("cache: maven"), file);
            if (job.contains("uses: ./sandbox/.github/actions/provision-regelsuche")) {
                assertTrue(setup.contains("uses: ./sandbox/.github/actions/cache-maven-verification\n"
                        + "        with:\n          sandbox-directory: sandbox"), file);
            }
            consumers++;
        }
        assertTrue(consumers > 0, file);
    }

    @Test
    @EnabledOnOs(OS.LINUX)
    void jobContainerRestoresTheHostedArchiveIntoItsMavenRepository(@TempDir Path temp) throws Exception {
        String preview = workflow("pinned-platform-status-preview.yml");
        String setup = step(preview, "Align the container and hosted Maven cache paths");
        assertTrue(preview.indexOf(setup) < preview.indexOf("uses: ./.github/actions/cache-maven-verification"));
        String script = setup.substring(setup.indexOf("run: |") + "run: |".length()).stripIndent();
        Path producer = Files.createDirectories(temp.resolve("host/home/runner/work/sandbox/sandbox"));
        Path repository = Files.createDirectories(temp.resolve("host/home/runner/.m2/repository"));
        Files.writeString(repository.resolve("fixture.jar"), "cached bytes", StandardCharsets.UTF_8);
        Path archive = temp.resolve("maven.tar");
        String entry = producer.relativize(repository).toString();
        assertEquals(0, new ProcessBuilder("tar", "-Pcf", archive.toString(), "-C", producer.toString(), entry)
                .inheritIO().start().waitFor());

        Path checkout = Files.createDirectories(temp.resolve("container/__w/sandbox/sandbox"));
        Path home = Files.createDirectories(temp.resolve("container/github/home"));
        Path environment = Files.createFile(temp.resolve("environment"));
        var align = new ProcessBuilder("bash", "-eu", "-c", script).inheritIO();
        align.environment().put("GITHUB_WORKSPACE", checkout.toString());
        align.environment().put("GITHUB_ENV", environment.toString());
        align.environment().put("HOME", home.toString());
        assertEquals(0, align.start().waitFor());
        assertEquals(0, align.start().waitFor());
        assertEquals(0, new ProcessBuilder("tar", "-Pxf", archive.toString(), "-C", checkout.toString())
                .inheritIO().start().waitFor());
        Path restored = home.resolve(".m2/repository");
        assertEquals("cached bytes", Files.readString(restored.resolve("fixture.jar"), StandardCharsets.UTF_8));
        assertTrue(Files.readString(environment, StandardCharsets.UTF_8).contains("-Dmaven.repo.local=" + restored));
    }

    @Test
    void linuxConsumersReadTheBuildArchiveAndWindowsReusesItsOwnDistributionCache() throws IOException {
        String restoreAction = "uses: ./.github/actions/cache-maven-verification";
        for (String consumer : new String[] { workflow("core-module-build.yml"),
                job(workflow("upstream-jdt-migration-qa.yml"), "validate-contract"),
                job(workflow("patched-jdt-ui-bundle.yml"), "p2-repository"),
                job(workflow("pr-auto-cleanup.yml"), "action-contract"),
                job(workflow("public-epp-installer.yml"), "public-epp") }) {
            assertTrue(consumer.contains(restoreAction), "Sandbox reactor consumers must use the completed reactor cache");
            assertFalse(consumer.contains("cache: maven"), "The setup-java cache uses a different archive namespace and path");
            assertFalse(consumer.contains("path: ~/.m2/repository"), "A second cache must not overwrite the verified archive");
            assertTrue(consumer.indexOf(restoreAction) < consumer.indexOf("./mvnw --batch-mode"));
        }
        String action = repositoryFile(".github/actions/cache-maven-verification/action.yml");
        String linux = step(action, "Restore the verified Linux Maven repository");
        String producer = repositoryCache(workflow("maven.yml"));
        String buildKey = producer.lines().map(String::strip).filter(line -> line.startsWith("key: "))
                .findFirst().orElseThrow().replace("${{ github.job }}", "build");
        assertTrue(linux.contains(buildKey));
        assertTrue(linux.contains("uses: actions/cache/restore@"));
        assertTrue(linux.contains("path: ~/.m2/repository"));
        for (String job : new String[] { "build", "quality-coverage" }) {
            assertTrue(linux.contains("maven-verification-v1-${{ runner.os }}-${{ runner.arch }}-" + job + "-\n"));
        }
        assertTrue(step(action, "Restore partial Maven dependencies only on a complete-cache miss")
                .contains("restore-keys: maven-verification-v1-${{ runner.os }}-${{ runner.arch }}-oomph-"));
        String windows = step(action, "Cache the Windows distribution Maven repository");
        assertTrue(windows.contains("if: runner.os == 'Windows'"));
        assertTrue(windows.contains("uses: actions/cache@"));
        assertTrue(windows.contains("path: ${{ steps.windows.outputs.repository }}"));
        assertTrue(windows.contains("setup-java-${{ runner.os }}-${{ steps.windows.outputs.arch }}-maven-"));
        assertTrue(windows.contains("maven-verification-v1-${{ runner.os }}-${{ runner.arch }}-distribution-\n"));
    }

    @Test
    void qualityFirstConsumersUseTheCoverageFingerprintWithoutOverlayingHits() throws IOException {
        String action = repositoryFile(".github/actions/cache-maven-verification/action.yml");
        String producerKey = repositoryCache(workflow("coverage.yml")).lines().map(String::strip)
                .filter(line -> line.startsWith("key: ")).findFirst().orElseThrow()
                .replace("${{ github.job }}", "coverage");
        Consumer<String> verify = candidate -> {
            assertSeparatedCacheFallbacks(candidate, "consumer");
            assertTrue(step(candidate, "Restore the verified Linux quality Maven repository").contains(producerKey),
                    "The optional first lookup must use the actual qualified coverage fingerprint");
        };
        verify.accept(action);
        String quality = step(action, "Restore the verified Linux quality Maven repository");
        String build = step(action, "Restore the verified Linux Maven repository");
        String partial = step(action, "Restore partial Maven dependencies only on a complete-cache miss");
        String qualityMiss = " && steps.quality_maven_cache.outputs.cache-matched-key == ''";
        String prefix = "maven-verification-v1-${{ runner.os }}-${{ runner.arch }}-";
        for (String changed : new String[] {
                action.replace("default: 'false'", "default: 'true'"),
                action.replace(quality, quality.replace("inputs.prefer-quality-cache == 'true'", "true")),
                action.replace(quality, quality.replace(".github/workflows/coverage.yml", ".github/workflows/maven.yml")),
                action.replace(quality, quality.replace("restore-keys: " + prefix + "quality-coverage-",
                        "restore-keys: |\n          " + prefix + "quality-coverage-\n          " + prefix + "build-")),
                action.replace(build, build.replace(qualityMiss, "")),
                action.replace(partial, partial.replace(qualityMiss, "")),
                action.replace("steps.quality_maven_cache.outputs.cache-matched-key == ''",
                        "steps.quality_maven_cache.outputs.cache-hit != 'true'"),
                action.replace(build, "").replace(quality, build + quality) }) {
            assertThrows(AssertionError.class, () -> verify.accept(changed));
        }
    }

    @Test
    void distributionEnablesQualityPriorityOnlyOnLinux() throws IOException {
        String source = workflow("distribution-smoke.yml");
        Consumer<String> verify = candidate -> {
            String restore = Stream.of(candidate.split("(?m)(?=^[ ]*- (?:name|uses): )"))
                    .filter(block -> block.contains("uses: ./.github/actions/cache-maven-verification"))
                    .findFirst().orElseThrow();
            assertTrue(restore.lines().map(String::strip)
                    .anyMatch("prefer-quality-cache: ${{ runner.os == 'Linux' }}"::equals));
            assertTrue(candidate.indexOf(restore) < candidate.indexOf(step(candidate, "Provision the pinned mathematics SDK")));
        };
        verify.accept(source);
        assertThrows(AssertionError.class, () -> verify.accept(source.replace("prefer-quality-cache:", "unused-input:")));
        assertThrows(AssertionError.class, () -> verify.accept(source.replace("runner.os == 'Linux'", "runner.os == 'Windows'")));
    }

    @Test
    void completeArchivesAreNotShadowedByBranchLocalScannerFallbacks() throws IOException {
        String maven = workflow("maven.yml");
        String action = repositoryFile(".github/actions/cache-maven-verification/action.yml");
        for (String restore : new String[] { repositoryCache(job(maven, "build")),
                repositoryCache(job(maven, "oomph")), repositoryCache(workflow("coverage.yml")),
                step(action, "Restore the verified Linux Maven repository") }) {
            assertCompleteArchivePrefixes(restore);
            for (String partial : new String[] { "${{ runner.os }}-maven-",
                    "${{ runner.os }}-maven-${{ hashFiles('**/pom.xml', 'sandbox_target/*.target') }}" }) {
                assertThrows(AssertionError.class, () -> assertCompleteArchivePrefixes(restore + partial + "\n"));
            }
        }
    }

    private static void assertCompleteArchivePrefixes(String restore) {
        assertFalse(restore.contains("${{ runner.os }}-maven-"),
                "GitHub searches every PR-scope prefix before main; partial scanner caches must not shadow verified archives");
    }

    @ParameterizedTest
    @ValueSource(strings = { "build", "oomph", "coverage", "consumer", "codeql", "codacy" })
    void partialRepositoriesCannotShadowCompleteCachesOnMain(String consumer) throws IOException {
        String scope = switch (consumer) {
            case "consumer" -> repositoryFile(".github/actions/cache-maven-verification/action.yml");
            case "build", "oomph" -> job(workflow("maven.yml"), consumer);
            default -> workflow(consumer + ".yml");
        };
        assertSeparatedCacheFallbacks(scope, consumer);
        String complete = completeRepositoryCache(scope, consumer);
        assertThrows(AssertionError.class, () -> assertSeparatedCacheFallbacks(scope.replace(complete,
                complete + "          maven-verification-v1-${{ runner.os }}-${{ runner.arch }}-oomph-\n"), consumer));
        assertThrows(AssertionError.class, () -> assertSeparatedCacheFallbacks(scope.replace(
                "outputs.cache-matched-key == ''", "outputs.cache-hit != 'true'"), consumer));
        if (consumer.equals("coverage") || consumer.equals("oomph")) {
            String build = step(scope, "Restore complete build dependencies only on a coverage-cache miss");
            String producerKey = repositoryCache(job(workflow("maven.yml"), "build")).lines().map(String::strip)
                    .filter(line -> line.startsWith("key: ")).findFirst().orElseThrow()
                    .replace("${{ github.job }}", "build");
            assertTrue(build.contains(producerKey), "The secondary lookup must use the actual build producer key");
            String coverageKey = repositoryCache(workflow("coverage.yml")).lines().map(String::strip)
                    .filter(line -> line.startsWith("key: ")).findFirst().orElseThrow()
                    .replace("${{ github.job }}", "coverage");
            assertTrue(complete.replace("${{ github.job }}", "coverage").contains(coverageKey),
                    "The first lookup must use the qualified coverage producer key");
            assertThrows(AssertionError.class, () -> assertSeparatedCacheFallbacks(scope.replace(complete,
                    complete + "            maven-verification-v1-${{ runner.os }}-${{ runner.arch }}-build-\n"), consumer));
            assertThrows(AssertionError.class, () -> assertSeparatedCacheFallbacks(scope.replace(build,
                    build.replace("outputs.cache-matched-key == ''", "outputs.cache-hit != 'true'")), consumer));
        }
        if (consumer.equals("consumer")) {
            String premature = step(scope, "Restore partial Maven dependencies only on a complete-cache miss")
                    .replace("Restore partial Maven dependencies only on a complete-cache miss", "Premature partial restore");
            assertThrows(AssertionError.class, () -> assertSeparatedCacheFallbacks(
                    scope.replace(complete, premature + complete), consumer));
        } else if (consumer.equals("build") || consumer.equals("oomph") || consumer.equals("coverage")) {
            assertThrows(AssertionError.class, () -> assertSeparatedCacheFallbacks(scope.replace(complete,
                    "      - uses: ./.github/actions/provision-regelsuche\n" + complete), consumer));
        }
    }

    private static String completeRepositoryCache(String scope, String consumer) {
        return switch (consumer) {
            case "consumer" -> step(scope, "Restore the verified Linux Maven repository");
            case "codeql", "codacy" -> step(scope, "Restore complete Maven dependencies");
            default -> repositoryCache(scope);
        };
    }

    private static void assertSeparatedCacheFallbacks(String scope, String consumer) {
        String complete = completeRepositoryCache(scope, consumer);
        String resolved = complete.replace("${{ github.job }}", consumer);
        String prefix = "maven-verification-v1-${{ runner.os }}-${{ runner.arch }}-";
        assertFalse(resolved.contains("-oomph-"),
                "A partial PR cache must not stop GitHub from searching complete caches on main");
        assertCompleteArchivePrefixes(resolved);
        assertTrue(complete.contains("uses: actions/cache/restore@v6"),
                "Only the restore action exports cache-matched-key and cache-primary-key");
        assertTrue(complete.contains("id: complete_maven_cache"));
        assertTrue(resolved.contains(prefix + "quality-coverage-"));
        String fallback = step(scope, "Restore partial Maven dependencies only on a complete-cache miss");
        String prerequisite = switch (consumer) {
            case "consumer" -> "runner.os == 'Linux' && ";
            case "coverage" -> "steps.gate.outputs.run == 'true' && ";
            case "codeql", "codacy" -> "steps.maven_cache.outputs.cache-matched-key == '' && ";
            default -> "";
        };
        String additionalMiss = "";
        if (consumer.equals("coverage") || consumer.equals("oomph")) {
            assertFalse(resolved.contains(prefix + "build-"),
                    "A PR build archive must not shadow coverage archives on main");
            String build = step(scope, "Restore complete build dependencies only on a coverage-cache miss");
            assertEquals("if: " + prerequisite
                    + "steps.complete_maven_cache.outputs.cache-matched-key == ''", condition(build));
            assertTrue(build.contains("id: build_maven_cache"));
            assertTrue(build.contains("uses: actions/cache/restore@v6"));
            assertTrue(build.contains("path: ~/.m2/repository"));
            assertTrue(build.contains(prefix + "build-"));
            assertFalse(build.contains("-quality-"));
            assertFalse(build.contains("-oomph-"));
            assertCompleteArchivePrefixes(build);
            assertTrue(scope.indexOf(complete) < scope.indexOf(build));
            assertTrue(scope.indexOf(build) < scope.indexOf(fallback));
            additionalMiss = " && steps.build_maven_cache.outputs.cache-matched-key == ''";
        } else {
            assertTrue(resolved.contains(prefix + "build-"));
            if (consumer.equals("consumer")) {
                additionalMiss = " && steps.quality_maven_cache.outputs.cache-matched-key == ''";
            }
        }
        assertEquals("if: " + prerequisite + "steps.complete_maven_cache.outputs.cache-matched-key == ''" + additionalMiss,
                condition(fallback),
                "A complete prefix match is usable even though cache-hit is false");
        assertTrue(scope.indexOf(complete) < scope.indexOf(fallback));
        assertTrue(fallback.contains("uses: actions/cache/restore@v6"));
        assertTrue(fallback.contains("path: ~/.m2/repository"));
        assertTrue(fallback.contains(prefix + "oomph-\n"));
        assertFalse(fallback.contains("-build-"));
        assertFalse(fallback.contains("-quality-coverage-"));
        if (consumer.equals("consumer")) {
            var input = Pattern.compile("(?m)^  prefer-quality-cache:\\R((?: {4}.+\\R)+)").matcher(scope);
            assertTrue(input.find(), "Quality priority must be an optional action input");
            assertTrue(input.group(1).contains("default: 'false'"), "Existing consumers retain their default lookup order");
            assertFalse(input.group(1).contains("required: true"));
            String quality = step(scope, "Restore the verified Linux quality Maven repository");
            assertEquals("if: runner.os == 'Linux' && inputs.prefer-quality-cache == 'true'", condition(quality));
            assertTrue(quality.contains("id: quality_maven_cache"));
            assertTrue(quality.contains("uses: actions/cache/restore@v6"));
            assertTrue(quality.contains("path: ~/.m2/repository"));
            assertTrue(quality.contains("restore-keys: " + prefix + "quality-coverage-"));
            assertFalse(quality.contains(prefix + "build-"));
            assertFalse(quality.contains(prefix + "oomph-"));
            assertEquals("if: runner.os == 'Linux' && steps.quality_maven_cache.outputs.cache-matched-key == ''",
                    condition(complete), "A quality prefix hit must prevent a build overlay");
            assertEquals(quality, repositoryCache(scope), "Only the optional quality lookup may precede the build lookup");
            assertEquals(3, scope.lines().filter(line -> line.strip().equals("path: ~/.m2/repository")).count(),
                    "No additional Linux repository restore may overwrite a complete archive");
            assertTrue(scope.indexOf(quality) < scope.indexOf(complete));
            assertFalse(scope.contains("uses: actions/cache/save@"), "Read-only consumers must not save restored archives");
        } else {
            assertTrue(scope.indexOf(fallback) < scope.indexOf(step(scope, "Provision the pinned mathematics SDK")),
                    "Both cache lookups must finish before SDK provisioning starts");
            if (consumer.equals("build") || consumer.equals("oomph") || consumer.equals("coverage")) {
                assertTrue(scope.indexOf(fallback) < scope.indexOf("uses: ./.github/actions/provision-regelsuche"),
                        "No earlier SDK action may bypass dependency restoration");
            }
        }
    }

    private static String condition(String step) {
        String declaration = step.lines().filter(line -> line.strip().startsWith("if: ")).findFirst().orElseThrow();
        String condition = declaration.strip();
        if (!condition.equals("if: >-") && !condition.equals("if: >")) return condition;
        String indentation = " ".repeat(declaration.indexOf("if: ") + 2);
        String continuation = step.substring(step.indexOf(declaration) + declaration.length());
        return "if: " + String.join(" ", continuation.lines().dropWhile(String::isBlank)
                .takeWhile(line -> line.isBlank() || line.startsWith(indentation))
                .map(String::strip).filter(line -> !line.isEmpty()).toList());
    }

    @Test
    @EnabledOnOs(OS.LINUX)
    void restoredTransferFailuresAreDiscardedWithoutDeletingArtifacts(@TempDir Path temp) throws Exception {
        Path script = repositoryPath("qa/regelsuche-sdk-bootstrap/clear-restored-maven-failures.sh");
        assertTrue(Files.isRegularFile(script), "Restore must discard stale download failures before Maven starts");
        Path repository = temp.resolve("repository with spaces");
        assertEquals(0, new ProcessBuilder("bash", script.toString(), repository.toString()).inheritIO().start().waitFor());
        assertFalse(Files.exists(repository), "A missing cache must remain missing");
        Path version = Files.createDirectories(repository.resolve("org/example/dependency/1"));
        for (String file : new String[] { "dependency-1.jar", "dependency-1.pom", "dependency-1.jar.sha256",
                "_remote.repositories", "maven-metadata-local.xml" }) {
            Files.writeString(version.resolve(file), "retained " + file, StandardCharsets.UTF_8);
        }
        Path failedJar = Files.writeString(version.resolve("dependency-1.jar.lastUpdated"), "cached HTTP 429", StandardCharsets.UTF_8);
        Path failedPom = Files.writeString(version.resolve("dependency-1.pom.lastUpdated"), "cached not found", StandardCharsets.UTF_8);
        Path outside = Files.createDirectories(temp.resolve("outside"));
        Path outsideFailure = Files.writeString(outside.resolve("outside.lastUpdated"), "not this repository", StandardCharsets.UTF_8);
        Files.createSymbolicLink(repository.resolve("external"), outside);
        Path alias = Files.createSymbolicLink(temp.resolve("repository-alias"), repository);
        assertEquals(0, new ProcessBuilder("bash", script.toString(), alias.toString()).inheritIO().start().waitFor());
        assertEquals(0, new ProcessBuilder("bash", script.toString(), alias.toString()).inheritIO().start().waitFor());
        assertFalse(Files.exists(failedJar));
        assertFalse(Files.exists(failedPom));
        assertTrue(Files.exists(outsideFailure), "Do not follow nested links outside the restored cache");
        for (String file : new String[] { "dependency-1.jar", "dependency-1.pom", "dependency-1.jar.sha256",
                "_remote.repositories", "maven-metadata-local.xml" }) {
            assertEquals("retained " + file, Files.readString(version.resolve(file), StandardCharsets.UTF_8));
        }
        String provision = repositoryFile(".github/actions/provision-regelsuche/action.yml");
        int cleanup = provision.indexOf("clear-restored-maven-failures.sh");
        assertTrue(cleanup >= 0 && cleanup < provision.indexOf("run: ./mvnw"));
        String cache = repositoryFile(".github/actions/cache-maven-verification/action.yml");
        String cleanCache = step(cache, "Discard restored Maven transfer failure markers");
        assertTrue(cleanCache.contains("working-directory: ${{ inputs.sandbox-directory }}"));
        assertTrue(cleanCache.contains("clear-restored-maven-failures.sh \"$HOME/.m2/repository\""));
        assertTrue(cache.indexOf(cleanCache) > cache.indexOf(step(cache, "Cache the Windows distribution Maven repository")),
                "Consumers that do not provision the SDK must also clear markers after all restores");
    }

    @ParameterizedTest
    @ValueSource(strings = { "maven.yml", "coverage.yml" })
    void mainCacheProducersAreNotCancelledByLaterPushes(String file) throws IOException {
        boolean coverage = file.equals("coverage.yml");
        String source = workflow(file);
        String indentation = coverage ? "    " : "";
        String scope = coverage ? job(source, "coverage") : source;
        var matcher = Pattern.compile("(?m)^" + indentation + "concurrency:\\R((?:"
                + indentation + "[ \\t].*\\R|\\R)*)").matcher(scope);
        assertTrue(matcher.find(), "The cache producer must retain serialization independently of publication");
        String concurrency = matcher.group(1);
        String group = file.equals("maven.yml") ? "${{ github.workflow }}-${{ github.ref }}"
                : "verified-quality-build-${{ github.ref }}";
        assertTrue(concurrency.lines().anyMatch(line -> line.strip().equals("group: " + group)),
                "Serialize main producers in a workflow-specific branch group");
        assertTrue(concurrency.lines().anyMatch(line -> line.strip()
                .equals("cancel-in-progress: ${{ github.event_name == 'pull_request' }}")),
                "Only superseded pull-request runs may cancel an active cache producer");
        assertFalse(concurrency.contains("queue: max"), "Only the latest pending revision needs to follow the active producer");
    }

    @Test
    void queuedQualityPublicationDoesNotHoldTheProducerLock() throws IOException {
        String source = workflow("coverage.yml");
        Consumer<String> verify = candidate -> {
            assertFalse(Pattern.compile("(?m)^concurrency:").matcher(candidate).find(),
                    "A queued Pages publisher must not block the next main cache producer");
            String producer = job(candidate, "coverage");
            String publisher = job(candidate, "publish-quality");
            assertTrue(producer.contains("group: verified-quality-build-${{ github.ref }}"));
            assertFalse(producer.contains("group: release-workflow"));
            assertTrue(publisher.contains("needs: coverage"));
            assertTrue(publisher.contains("if: needs.coverage.outputs.publish == 'true'"));
            assertTrue(publisher.contains("group: release-workflow\n      cancel-in-progress: false\n      queue: max"),
                    "The existing shared publication queue must remain serialized without cancellation");
            String artifact = "name: quality-site-${{ github.run_id }}-${{ github.run_attempt }}";
            assertTrue(step(producer, "Retain complete site for serialized publication").contains(artifact));
            assertTrue(publisher.contains(artifact) && publisher.contains("ref: ${{ github.sha }}"),
                    "Each publisher must retain its exact source and producer artifact");
        };
        verify.accept(source);
        String publisher = job(source, "publish-quality");
        for (String changed : new String[] {
                source.replace("jobs:\n", "concurrency:\n  group: verified-quality-${{ github.ref }}\njobs:\n"),
                source.replace("verified-quality-build-${{ github.ref }}", "release-workflow"),
                source.replace(publisher, publisher.replace("queue: max", "queue: single")),
                source.replace(publisher, publisher.replace("github.run_id", "github.run_number")),
                source.replace(publisher, publisher.replace("if: needs.coverage.outputs.publish == 'true'", "if: always()")) }) {
            assertThrows(AssertionError.class, () -> verify.accept(changed));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = { "maven.yml", "coverage.yml" })
    void completeArchivesQualifyStandaloneOomphBeforeSavingAndPublishingTests(String file) throws IOException {
        boolean coverage = file.equals("coverage.yml");
        String scope = job(workflow(file), coverage ? "coverage" : "build");
        assertStandaloneOomphBeforeCache(scope, coverage);
        String unit = step(scope, "Verify standalone Oomph unit tests before caching");
        String save = step(scope, "Save successfully verified Maven dependencies");
        String reports = step(scope, coverage ? "Collect JUnit results" : "Publish JUnit annotations");
        assertThrows(AssertionError.class, () -> assertStandaloneOomphBeforeCache(scope.replace(unit, ""), coverage));
        for (String[] change : new String[][] {
                { "help test", "help compile" },
                { "help test", "help test -DskipTests" },
                { "help test", "help test -Dmaven.test.skip=true" },
                { "-Pm2e-jar-plugin ", "" },
                { "org.apache.maven.plugins:maven-jar-plugin:help ", "" },
                { "org.apache.maven.plugins:maven-jar-plugin:help test", "test org.apache.maven.plugins:maven-jar-plugin:help" } }) {
            assertThrows(AssertionError.class, () -> assertStandaloneOomphBeforeCache(
                    scope.replace(unit, unit.replace(change[0], change[1])), coverage));
        }
        assertThrows(AssertionError.class, () -> assertStandaloneOomphBeforeCache(
                scope.replace(unit, unit + "        continue-on-error: true\n"), coverage));
        assertThrows(AssertionError.class, () -> assertStandaloneOomphBeforeCache(
                scope.replace(unit, "").replace(save, save + unit), coverage));
        assertThrows(AssertionError.class, () -> assertStandaloneOomphBeforeCache(
                scope.replace(reports, "").replace(unit, reports + unit), coverage));
        if (coverage) {
            assertThrows(AssertionError.class, () -> assertStandaloneOomphBeforeCache(
                    scope.replace(unit, unit.replace("steps.gate.outputs.run == 'true'", "always()")), true));
        }
    }

    private static void assertStandaloneOomphBeforeCache(String scope, boolean coverage) {
        String unit = step(scope, "Verify standalone Oomph unit tests before caching");
        assertEquals("./mvnw --batch-mode --no-transfer-progress -f sandbox_oomph/pom.xml "
                + "-Pm2e-jar-plugin org.apache.maven.plugins:maven-jar-plugin:help test", foldedRun(unit),
                "Qualify the active m2e JAR plugin and the standalone Oomph test dependencies before saving the archive");
        assertFalse(unit.contains("continue-on-error:"), "An incomplete repository must not be saved");
        assertEquals(coverage ? "if: steps.gate.outputs.run == 'true'" : "",
                unit.lines().map(String::strip).filter(line -> line.startsWith("if:")).findFirst().orElse(""));
        assertTrue(scope.indexOf(step(scope, coverage ? "Build the complete coverage reactor"
                : "Maven Wrapper clean verify")) < scope.indexOf(unit));
        assertTrue(scope.indexOf(unit) < scope.indexOf(step(scope, "Save successfully verified Maven dependencies")));
        assertTrue(scope.indexOf(unit) < scope.indexOf(step(scope,
                coverage ? "Collect JUnit results" : "Publish JUnit annotations")),
                "JUnit publication must include the standalone Oomph results");
    }

    @Test
    void nativeOomphPreparesTheActiveM2eJarPluginBeforeProvisioning() throws IOException {
        String scope = job(workflow("maven.yml"), "oomph");
        assertNativeOomphPreparation(scope);
        String verification = step(scope, "Verify fresh provisioning and manual setup after restart");
        String save = step(scope, "Save successfully verified Oomph dependencies");
        for (String[] change : new String[][] {
                { "-Pm2e-jar-plugin ", "" },
                { "org.apache.maven.plugins:maven-jar-plugin:help ", "" },
                { "org.apache.maven.plugins:maven-jar-plugin:help verify", "verify org.apache.maven.plugins:maven-jar-plugin:help" },
                { "-Doomph.integration=true", "-Doomph.integration=false" },
                { "help verify", "help verify -DskipTests" },
                { "help verify", "help verify -Dmaven.test.skip=true" },
                { "./mvnw", "mvn" } }) {
            assertThrows(AssertionError.class, () -> assertNativeOomphPreparation(
                    scope.replace(verification, verification.replace(change[0], change[1]))));
        }
        assertThrows(AssertionError.class, () -> assertNativeOomphPreparation(scope.replace(verification, "")));
        assertThrows(AssertionError.class, () -> assertNativeOomphPreparation(scope.replace(verification,
                verification + "        continue-on-error: true\n")));
        assertThrows(AssertionError.class, () -> assertNativeOomphPreparation(scope.replace(verification,
                verification.replace("        run: >-", "        if: false\n        run: >-"))));
        assertThrows(AssertionError.class, () -> assertNativeOomphPreparation(
                scope.replace(verification, "").replace(save, save + verification)));
    }

    private static void assertNativeOomphPreparation(String scope) {
        String verification = step(scope, "Verify fresh provisioning and manual setup after restart");
        assertEquals("xvfb-run --auto-servernum ./mvnw --batch-mode --no-transfer-progress "
                + "-f sandbox_oomph/pom.xml -Pm2e-jar-plugin -Doomph.integration=true "
                + "-Dsandbox.oomph.ref=\"$CANDIDATE_REF\" -Dsandbox.oomph.repository=\"$CANDIDATE_REPOSITORY\" "
                + "-Dsandbox.oomph.commit=\"$CANDIDATE_COMMIT\" "
                + "org.apache.maven.plugins:maven-jar-plugin:help verify", foldedRun(verification),
                "Resolve the IDE-only JAR plugin before native provisioning can enter m2e");
        assertFalse(verification.contains("continue-on-error:"), "A failed native verification must prevent cache publication");
        assertFalse(verification.lines().map(String::strip).anyMatch(line -> line.startsWith("if:")),
                "An enabled Oomph job must execute its native verification");
        assertTrue(scope.indexOf(verification) < scope.indexOf(step(scope, "Save successfully verified Oomph dependencies")));
    }

    private static String foldedRun(String step) {
        var declaration = Pattern.compile("(?m)^[ ]*run: >-\\r?$").matcher(step);
        assertTrue(declaration.find(), "The Maven invocation must be one folded command");
        return String.join(" ", step.substring(declaration.end()).strip().lines().map(String::strip).toList());
    }

    @ParameterizedTest
    @ValueSource(strings = { "maven.yml", "coverage.yml" })
    void completeArchivesQualifyCleanupReviewAndRetainItsNestedReports(String file) throws IOException {
        boolean coverage = file.equals("coverage.yml");
        String scope = job(workflow(file), coverage ? "coverage" : "build");
        assertCleanupReviewBeforeCache(scope, coverage);
        String unit = step(scope, "Verify standalone Cleanup Review tests before caching");
        String save = step(scope, "Save successfully verified Maven dependencies");
        String reports = step(scope, coverage ? "Collect JUnit results" : "Publish JUnit annotations");
        String upload = step(scope, coverage ? "Upload available metric evidence" : "Upload raw test reports");
        assertThrows(AssertionError.class, () -> assertCleanupReviewBeforeCache(scope.replace(unit, ""), coverage));
        for (String replacement : new String[] { "pom-cleanup-review.xml compile", "pom-cleanup-review.xml test -DskipTests" }) {
            assertThrows(AssertionError.class, () -> assertCleanupReviewBeforeCache(
                    scope.replace(unit, unit.replace("pom-cleanup-review.xml test", replacement)), coverage));
        }
        assertThrows(AssertionError.class, () -> assertCleanupReviewBeforeCache(
                scope.replace(unit, unit + "        continue-on-error: true\n"), coverage));
        assertThrows(AssertionError.class, () -> assertCleanupReviewBeforeCache(
                scope.replace(unit, "").replace(save, save + unit), coverage));
        assertThrows(AssertionError.class, () -> assertCleanupReviewBeforeCache(
                scope.replace(reports, "").replace(unit, reports + unit), coverage));
        String nested = "sandbox_common_test/target/cleanup-review/surefire-reports/";
        assertThrows(AssertionError.class, () -> assertCleanupReviewBeforeCache(
                scope.replace(reports, reports.replace(nested + "TEST-*.xml", "")), coverage));
        assertThrows(AssertionError.class, () -> assertCleanupReviewBeforeCache(
                scope.replace(upload, upload.replace(nested + "**", "")), coverage));
        if (coverage) {
            assertThrows(AssertionError.class, () -> assertCleanupReviewBeforeCache(
                    scope.replace(unit, unit.replace("steps.gate.outputs.run == 'true'", "always()")), true));
        }
    }

    private static void assertCleanupReviewBeforeCache(String scope, boolean coverage) {
        String unit = step(scope, "Verify standalone Cleanup Review tests before caching");
        assertTrue(unit.lines().map(String::strip).anyMatch(
                "run: ./mvnw --batch-mode --no-transfer-progress -f sandbox_common_test/pom-cleanup-review.xml test"::equals),
                "Qualify the alternate POM's actual test dependency closure before saving the repository");
        assertFalse(unit.contains("continue-on-error:"), "Failed standalone tests must prevent a qualified cache save");
        assertEquals(coverage ? "if: steps.gate.outputs.run == 'true'" : "",
                unit.lines().map(String::strip).filter(line -> line.startsWith("if:")).findFirst().orElse(""));
        assertTrue(scope.indexOf(step(scope, "Verify standalone Oomph unit tests before caching")) < scope.indexOf(unit));
        assertTrue(scope.indexOf(unit) < scope.indexOf(step(scope, "Save successfully verified Maven dependencies")));
        String reports = step(scope, coverage ? "Collect JUnit results" : "Publish JUnit annotations");
        String upload = step(scope, coverage ? "Upload available metric evidence" : "Upload raw test reports");
        assertTrue(scope.indexOf(unit) < scope.indexOf(reports));
        assertTrue(scope.indexOf(unit) < scope.indexOf(upload));
        String nested = "sandbox_common_test/target/cleanup-review/surefire-reports/";
        assertTrue(reports.lines().map(String::strip).anyMatch((nested + "TEST-*.xml")::equals),
                "JUnit totals must include the alternate POM's nested reports");
        assertTrue(upload.lines().map(String::strip).anyMatch((nested + "**")::equals),
                "Retain the nested XML and text diagnostics as source evidence");
    }

    @ParameterizedTest
    @ValueSource(strings = { ".github/workflows/maven.yml", ".github/workflows/coverage.yml",
            ".github/actions/cache-maven-verification/action.yml", ".github/workflows/codeql.yml",
            ".github/workflows/codacy.yml", ".github/workflows/eclipse-help-screenshots.yml" })
    void canonicalRepositoryKeysIncludeTheActiveAlternatePom(String path) throws IOException {
        String source = repositoryFile(path);
        assertAlternatePomInCanonicalKeys(source);
        assertThrows(AssertionError.class, () -> assertAlternatePomInCanonicalKeys(
                source.replace("'**/pom-cleanup-review.xml', ", "")));
    }

    private static void assertAlternatePomInCanonicalKeys(String source) {
        var keys = source.lines().filter(line -> line.contains("maven-verification-v1-")
                && line.contains("hashFiles(")).toList();
        assertFalse(keys.isEmpty(), "Exercise actual canonical producer or consumer keys");
        for (String key : keys) {
            assertTrue(key.contains("'**/pom-cleanup-review.xml'"),
                    "Every canonical cache lookup must include the active alternate POM: " + key);
        }
    }

    @Test
    void completeRepositoryKeysAreSavedOnlyAfterTheirVerification() throws IOException {
        String build = job(workflow("maven.yml"), "build");
        String coverage = workflow("coverage.yml");
        String oomph = job(workflow("maven.yml"), "oomph");
        for (String scope : new String[] { build, coverage }) {
            String save = step(scope, "Save successfully verified Maven dependencies");
            assertTrue(save.contains("uses: actions/cache/save@v6"));
            assertTrue(save.contains("path: ~/.m2/repository"));
            assertTrue(save.contains("key: ${{ steps.complete_maven_cache.outputs.cache-primary-key }}"));
            String prerequisite = "github.ref == 'refs/heads/main' && "
                    + (scope == coverage ? "steps.gate.outputs.run == 'true' && " : "");
            // Without a status function, Actions requires success() before evaluating this condition.
            assertEquals("if: " + prerequisite + "steps.complete_maven_cache.outputs.cache-hit != 'true'"
                    + " && steps.complete_maven_cache.outputs.cache-primary-key != ''", condition(save));
            assertFalse(save.contains("always()"));
            assertFalse(save.contains("failure()"));
            assertEquals(1, scope.lines().filter(line -> line.strip().startsWith("uses: actions/cache/save@")).count(),
                    "Each complete reactor must save at most one archive");
            String gate = step(scope, scope == build ? "Maven Wrapper clean verify"
                    : "Verify 63% JaCoCo line coverage and retain source evidence");
            assertTrue(scope.indexOf(gate) < scope.indexOf(save));
            if (scope == build) {
                String sdk = step(build, "Verify isolated SDK bootstrap tests before caching");
                String command = "run: ./mvnw --batch-mode --no-transfer-progress -f qa/regelsuche-sdk-bootstrap/pom.xml test";
                assertTrue(sdk.lines().map(String::strip).anyMatch(command::equals));
                assertTrue(step(oomph, "Verify the isolated source SDK bootstrap").lines().map(String::strip)
                        .anyMatch(command::equals), "Both consumers must qualify the same SDK bootstrap dependencies");
                assertFalse(sdk.contains("continue-on-error: true"));
                assertTrue(build.indexOf(gate) < build.indexOf(sdk));
                assertTrue(build.indexOf(sdk) < build.indexOf(save));
            } else {
                Consumer<String> assertReactorBeforeSave = candidate -> assertTrue(candidate.indexOf(
                        step(candidate, "Build the complete coverage reactor")) < candidate.indexOf(
                        step(candidate, "Save successfully verified Maven dependencies")));
                assertReactorBeforeSave.accept(scope);
                String reactor = step(scope, "Build the complete coverage reactor");
                assertThrows(AssertionError.class, () -> assertReactorBeforeSave.accept(
                        scope.replace(reactor, "").replace(save, save + reactor)));
            }
        }
        String lookup = step(oomph, "Locate the exact Oomph dependency cache");
        assertTrue(lookup.contains("key: maven-verification-v1-${{ runner.os }}-${{ runner.arch }}-oomph-"));
        assertTrue(lookup.contains("lookup-only: true"), "Do not restore the small exact key ahead of full archives");
        String save = step(oomph, "Save successfully verified Oomph dependencies");
        assertTrue(save.contains("key: ${{ steps.oomph_maven_key.outputs.cache-primary-key }}"),
                "Generated POMs must not change the key between restore and save");
        assertEquals("if: github.ref == 'refs/heads/main' && "
                + "steps.complete_maven_cache.outputs.cache-matched-key == '' && "
                + "steps.build_maven_cache.outputs.cache-matched-key == '' && "
                + "steps.oomph_maven_key.outputs.cache-hit != 'true' && "
                + "steps.oomph_maven_key.outputs.cache-primary-key != ''", condition(save),
                "Oomph must not copy either complete archive or publish a private PR repository");
        assertFalse(save.contains("always()"));
        assertTrue(oomph.indexOf(lookup) < oomph.indexOf(step(oomph, "Provision the pinned mathematics SDK")));
        assertTrue(oomph.indexOf(step(oomph, "Verify fresh provisioning and manual setup after restart")) < oomph.indexOf(save));
    }

    @Test
    void pinnedSwtUsesTheMatchingReleaseAndIdenticalExecutedRuntimeCohorts() throws IOException {
        assertSwtReleaseCohort(workflow("benchmark.yml"), repositoryFile("qa/math-optimization/run-swt-before-after.sh"));
    }

    @Test
    void swtReleaseContractRejectsChangedPinsAndWeakenedVerification() throws IOException {
        String workflow = workflow("benchmark.yml");
        String script = repositoryFile("qa/math-optimization/run-swt-before-after.sh");
        assertSwtReleaseCohort(workflow, script);
        for (String required : new String[] {
                "16080ee4c2ef7af8d1bb9369a2e0e8062b5145d0",
                "390701ac18f24f89c1348d7aab356b24e0ebaa14" }) {
            assertThrows(AssertionError.class, () -> assertSwtReleaseCohort(workflow.replace(required, "main"), script));
            assertThrows(AssertionError.class, () -> assertSwtReleaseCohort(workflow, script.replace(required, "main")));
        }
        for (String required : new String[] {
                "-Declipse-sdk-repo=https://download.eclipse.org/eclipse/updates/4.42/R-4.42-202611252300/",
                "command+=(--offline)", "-DskipNativeTests=false",
                "[[ \"$baseline_runtime_status\" == 0 ]]", "[[ \"$generated_runtime_status\" == 0 ]]",
                "[[ \"$comparison_status\" == 0 ]]",
                "JUnitXmlInventoryComparatorTest#configuredUpstreamEvidenceIsComparedByMaven,SwtUpstreamInventoryTest#configuredSwtModulesPreserveExecutedTests",
                "cmp \"$OUTPUT/baseline-runtime-jars.sha256\" \"$OUTPUT/generated-runtime-jars.sha256\"" }) {
            assertThrows(AssertionError.class, () -> assertSwtReleaseCohort(workflow, script.replace(required, "")), required);
        }
    }

    private static void assertSwtReleaseCohort(String workflow, String script) {
        String swt = job(workflow, "swt-before-after");
        String source = "16080ee4c2ef7af8d1bb9369a2e0e8062b5145d0";
        String releng = "390701ac18f24f89c1348d7aab356b24e0ebaa14";
        assertTrue(step(swt, "Checkout pinned SWT with its matching native binaries").contains("ref: " + source));
        assertTrue(step(swt, "Check out the matching Eclipse platform build inputs").contains("ref: " + releng));
        assertTrue(script.contains("COMMIT=" + source));
        assertTrue(script.contains("RELENG_COMMIT=" + releng));
        assertTrue(script.contains("[[ $(git -C \"$RELENG\" rev-parse HEAD:eclipse.platform.swt) == \"$COMMIT\" ]]"));
        assertTrue(script.contains("git -C \"$RELENG\" diff --exit-code HEAD -- eclipse-platform-parent eclipse.platform.releng.prereqs.sdk"));
        String execution = step(swt, "Run complete upstream Linux GTK tests before and after");
        assertTrue(execution.contains("bash sandbox/qa/math-optimization/run-swt-before-after.sh"));
        assertFalse(swt.contains("SANDBOX_SWT_BASELINE_OFFLINE"), "An approximate cache hit cannot select an offline baseline");
        assertTrue(script.contains("-Declipse-sdk-repo=https://download.eclipse.org/eclipse/updates/4.42/R-4.42-202611252300/"));
        assertTrue(script.contains("if [[ \"$phase\" == generated || \"${SANDBOX_SWT_BASELINE_OFFLINE:-false}\" == true ]]; then"));
        assertTrue(script.contains("command+=(--offline)"));
        assertTrue(script.contains("-DskipNativeTests=false"));
        for (String phase : new String[] { "baseline", "generated" }) {
            assertTrue(script.contains("run_upstream " + phase));
            assertTrue(script.contains("java \"$RUNTIME_TOOL\" cohort \"$OUTPUT/" + phase
                    + "\" \"$HOME/.m2/repository\" \"$OUTPUT/" + phase + "-runtime-jars.sha256\""));
        }
        assertTrue(script.contains("[[ \"$(cat \"$OUTPUT/baseline-exit-code.txt\")\" == 0 ]]"));
        assertTrue(script.contains("[[ \"$(cat \"$OUTPUT/generated-exit-code.txt\")\" == 0 ]]"));
        assertTrue(script.contains("[[ \"$comparison_status\" == 0 ]]"));
        assertTrue(script.contains("-Dtest=JUnitXmlInventoryComparatorTest#configuredUpstreamEvidenceIsComparedByMaven,SwtUpstreamInventoryTest#configuredSwtModulesPreserveExecutedTests"));
        assertTrue(script.contains("[[ \"$baseline_runtime_status\" == 0 ]]"));
        assertTrue(script.contains("[[ \"$generated_runtime_status\" == 0 ]]"));
        assertTrue(script.contains("cmp \"$OUTPUT/baseline-runtime-jars.sha256\" \"$OUTPUT/generated-runtime-jars.sha256\""));
    }

    @Test
    void swtCanSeedItsCacheFromSuccessfulMathematicsDependencies() throws IOException {
        assertSwtMathematicsSeed(workflow("benchmark.yml"));
    }

    @Test
    void completeSwtCachesAreSearchedBeforeBranchLocalSeeds() throws IOException {
        String original = workflow("benchmark.yml");
        assertSwtCachePriority(original);
        String swt = job(original, "swt-before-after");
        String complete = step(swt, "Restore SWT mathematics Maven dependencies");
        String partial = step(swt, "Restore mathematics seed only on a complete SWT cache miss");
        String miss = "if: steps.swt_maven_cache.outputs.cache-matched-key == ''";
        for (String changed : new String[] {
                original.replace(complete, complete.replace("restore-keys: ",
                        "restore-keys: ${{ needs.guarded-root.outputs.swt-qa-cache }}\n          unused: ")),
                original.replace(complete, complete + "          fallback: maven-verification-v1-\n"),
                original.replace(partial, partial.replace(miss, "if: steps.swt_maven_cache.outputs.cache-hit != 'true'")),
                original.replace(partial, partial.replace(miss, "if: always()")),
                original.replace(partial, partial.replace("steps.swt_maven_cache.outputs.cache-primary-key", "github.sha")),
                original.replace(partial, "").replace(complete, partial + complete) }) {
            assertThrows(AssertionError.class, () -> assertSwtCachePriority(changed));
        }
    }

    @Test
    void swtSeedRequiresMatchingPathsSuccessfulTestsAndColdFallback() throws IOException {
        String original = workflow("benchmark.yml");
        assertSwtMathematicsSeed(original);
        String save = step(original, "Save resolved mathematics dependencies for SWT");
        assertThrows(AssertionError.class, () -> assertSwtMathematicsSeed(original.replace(save,
                save.replace("~/.m2/repository", "/home/runner/.m2/repository"))));
        assertThrows(AssertionError.class, () -> assertSwtMathematicsSeed(original.replace(save,
                save.replace("if: ", "if: always() && "))));
        assertThrows(AssertionError.class, () -> assertSwtMathematicsSeed(original.replace(
                "${{ needs.guarded-root.outputs.swt-qa-cache }}", "")));
        assertThrows(AssertionError.class, () -> assertSwtMathematicsSeed(original.replace(
                "!cancelled() && needs.benchmark-scope.result", "success() && needs.benchmark-scope.result")));
        String seed = step(original, "Restore the successful mathematics dependency seed");
        assertThrows(AssertionError.class, () -> assertSwtMathematicsSeed(original.replace(seed,
                seed + "          lookup-only: true\n")));
        assertThrows(AssertionError.class, () -> assertSwtMathematicsSeed(original.replace(seed,
                seed.replace("restore-keys: maven-swt-qa-v1-${{ runner.os }}-${{ runner.arch }}-", ""))));
        String provision = "      - uses: ./.github/actions/provision-regelsuche\n";
        assertThrows(AssertionError.class, () -> assertSwtMathematicsSeed(original.replace(seed, "")
                .replace(provision, provision + seed)));
    }

    private static void assertSwtMathematicsSeed(String workflow) {
        String swt = job(workflow, "swt-before-after");
        String producer = job(workflow, "guarded-root");
        String lookup = step(producer, "Restore the successful mathematics dependency seed");
        String save = step(producer, "Save resolved mathematics dependencies for SWT");
        String restore = step(swt, "Restore mathematics seed only on a complete SWT cache miss");
        for (String archive : new String[] { lookup, save, restore })
            assertTrue(archive.lines().anyMatch(line -> line.strip().equals("path: ~/.m2/repository")),
                    "The literal input path participates in the Actions cache version");
        for (String optional : new String[] { lookup, save })
            assertTrue(optional.contains("continue-on-error: true"));
        assertTrue(lookup.contains("uses: actions/cache/restore@v6") && !lookup.contains("lookup-only: true"));
        assertTrue(lookup.contains("id: qa-seed") && lookup.contains("key: maven-swt-qa-v1-"));
        assertTrue(lookup.contains("restore-keys: maven-swt-qa-v1-${{ runner.os }}-${{ runner.arch }}-"));
        assertTrue(producer.indexOf(lookup) < producer.indexOf("uses: ./.github/actions/provision-regelsuche"),
                "Restore the successful seed before verifying the current SDK and running qualification");
        assertTrue(lookup.contains("'qa/math-optimization/pom.xml'")
                && lookup.contains("'qa/regelsuche-sdk-bootstrap/pom.xml'"));
        assertTrue(save.contains("uses: actions/cache/save@v6"));
        assertTrue(save.contains("if: steps.qa-seed.outputs.cache-hit != 'true'"
                + " && steps.qa-seed.outputs.cache-primary-key != ''"));
        String key = "${{ steps.qa-seed.outputs.cache-primary-key }}";
        assertTrue(save.contains("key: " + key) && producer.contains("swt-qa-cache: " + key));
        String qualification = step(producer, "Check benchmark isolation, exact outputs and artifact freshness");
        assertTrue(producer.indexOf(qualification) < producer.indexOf(save));
        assertTrue(swt.contains("needs: [benchmark-scope, guarded-root]"));
        String eligible = "if: ${{ !cancelled() && needs.benchmark-scope.result == 'success'"
                + " && needs.benchmark-scope.outputs.run == 'true' }}";
        assertTrue(swt.lines().map(String::strip).anyMatch(eligible::equals),
                "A failed seed producer must not skip an otherwise qualifying SWT job");
        int seed = restore.indexOf("${{ needs.guarded-root.outputs.swt-qa-cache }}");
        assertTrue(seed >= 0 && seed < restore.indexOf("maven-verification-v1-"),
                "Prefer the exact resolved QA seed before an incomplete generic build archive");
        assertTrue(swt.indexOf(restore) < swt.indexOf(step(swt, "Provision the pinned mathematics SDK")));
    }

    private static void assertSwtCachePriority(String workflow) {
        String swt = job(workflow, "swt-before-after");
        String complete = step(swt, "Restore SWT mathematics Maven dependencies");
        String partial = step(swt, "Restore mathematics seed only on a complete SWT cache miss");
        assertEquals(complete, repositoryCache(swt));
        assertTrue(complete.contains("id: swt_maven_cache"));
        assertTrue(complete.contains("key: maven-swt-math-v1-${{ runner.os }}-${{ runner.arch }}-${{ hashFiles("));
        assertTrue(complete.contains("restore-keys: maven-swt-math-v1-${{ runner.os }}-${{ runner.arch }}-\n"));
        assertFalse(complete.contains("needs.guarded-root.outputs.swt-qa-cache"),
                "A branch seed must not prevent the complete lookup from reaching main");
        assertFalse(complete.contains("maven-verification-v1-") || complete.contains("${{ runner.os }}-maven-"));
        assertEquals("if: steps.swt_maven_cache.outputs.cache-matched-key == ''", condition(partial),
                "An exact or prefix SWT hit must prevent a partial archive overlay");
        assertTrue(partial.contains("key: ${{ steps.swt_maven_cache.outputs.cache-primary-key }}"),
                "A failed seed producer must still leave a nonempty fallback key");
        for (String restore : new String[] { complete, partial }) {
            assertTrue(restore.contains("uses: actions/cache/restore@v6"));
            assertTrue(restore.contains("path: ~/.m2/repository"));
        }
        assertTrue(swt.indexOf(complete) < swt.indexOf(partial));
        assertEquals(2, swt.lines().filter(line -> line.strip().equals("uses: actions/cache/restore@v6")).count(),
                "Only the complete lookup and its guarded partial fallback may restore SWT archives");
    }

    private static String job(String workflow, String name) {
        var match = Pattern.compile("(?ms)^  " + Pattern.quote(name) + ":.*?(?=^  [\\w-]+:|\\z)")
                .matcher(workflow);
        assertTrue(match.find(), "Missing workflow job: " + name);
        return match.group();
    }

    private static String repositoryCache(String workflow) {
        return Stream.of(workflow.split("(?m)(?=^[ ]*- (?:name|uses): )"))
                .filter(block -> block.contains("path: ~/.m2/repository"))
                .filter(block -> !block.contains("uses: actions/cache/save@"))
                .filter(block -> !block.contains("lookup-only: true"))
                .findFirst().orElseThrow(() -> new AssertionError("No Maven dependency restore step"));
    }

    private static void assertPinned(String workflow, Invocation invocation) {
        String bootstrap = step(workflow, "Verify pinned Maven Wrapper");
        assertTrue(bootstrap.contains("run: ./mvnw --batch-mode --no-transfer-progress --version"));
        String execution = step(workflow, invocation.step());
        assertTrue(execution.contains(invocation.command()), invocation.step());
        assertFalse(Pattern.compile("(?<![\\w./-])mvn(?:\\.cmd)?\\s").matcher(execution).find(), invocation.step());
        assertFalse(workflow.contains("maven.resolver.validation"), "Do not turn off coordinate validation");
        if (invocation.step().startsWith("Reproduce ")) {
            assertTrue(execution.contains("-f sandbox_help_build/pom.xml"));
            assertTrue(execution.contains("-Phelp-screenshots"));
            assertTrue(execution.contains("clean verify"));
            assertTrue(execution.contains("-Dtycho.localArtifacts=ignore"));
            assertFalse(execution.contains("-DskipTests"), "Screenshot verification must execute its tests");
            assertFalse(execution.contains("-Dmaven.test.skip"), "Screenshot tests must be compiled and executed");
            String testClass = "eclipse-help-screenshots.yml".equals(invocation.file())
                    ? "SandboxHelpScreenshotsMergeGateSWTBotTest" : "SandboxAtomicPreviewPatchedJdtSWTBotTest";
            assertTrue(execution.contains("-Dhelp.screenshot.testClass=org.sandbox.jdt.ui.helper.views." + testClass));
        } else if (invocation.step().equals("Build, verify and provision the pinned LTK runtime through Maven")) {
            assertTrue(execution.contains("-Dsandbox.ltk.maven=\"$GITHUB_WORKSPACE/mvnw\""),
                    "The nested LTK build must use the same pinned Maven");
            assertTrue(execution.contains("-Dtest=LtkRuntimePatchTest,LtkRuntimeMetadataTest,PinnedLtkRuntimeIT"));
        } else if (invocation.step().equals("Maven distribution build and verification")) {
            assertTrue(execution.contains("-Pdistribution"));
            assertTrue(execution.contains("clean verify"));
            assertTrue(execution.contains("-Dtycho.localArtifacts=ignore"));
            if ("deploy-release.yml".equals(invocation.file())) {
                String validation = step(workflow, "Validate requested version and immutable starting state");
                assertTrue(validation.contains("if [[ \"$skip_tests\" == 'true' && \"$dry_run\" != 'true' ]]; then"),
                        "Published releases must reject skipped tests");
                assertTrue(validation.contains("Published releases may not skip tests."));
                assertTrue(execution.contains("test_args=()"));
                assertTrue(execution.contains("clean verify \"${test_args[@]}\""));
            } else {
                assertFalse(execution.contains("-DskipTests"), "Distribution verification must execute its tests");
            }
            assertFalse(execution.contains("-Dmaven.test.skip"), "Distribution tests must be compiled and executed");
            if ("distribution-smoke.yml".equals(invocation.file())) {
                assertTrue(execution.contains("-Dsandbox.math.retainHeadlessProbe=true clean verify"));
            }
        } else if (invocation.step().equals("Verify installed mathematics without a display")) {
            assertTrue(execution.contains("exec:java@verify-installed-mathematics"));
        } else if (invocation.step().equals("Build Eclipse product")) {
            assertTrue(execution.contains("-Dtycho.localArtifacts=ignore"));
            assertTrue(execution.contains("-Pproduct clean verify -DskipTests"));
            assertFalse(Pattern.compile("(?:^|\\s)-T(?:\\s|\\d)").matcher(execution).find(),
                    "Keep the mixed Maven/bnd/Tycho product build sequential");
        }
    }

    private static String step(String workflow, String name) {
        var start = Pattern.compile("(?m)^([ ]*)- name: " + Pattern.quote(name) + "\\r?$").matcher(workflow);
        assertTrue(start.find(), "Missing workflow step: " + name);
        int position = start.start(), after = start.end(), indentation = start.group(1).length();
        assertFalse(start.find(), "Duplicate workflow step: " + name);
        var next = Pattern.compile("(?m)^[ ]{" + indentation + "}- ").matcher(workflow);
        return workflow.substring(position, next.find(after) ? next.start() : workflow.length());
    }

    private static String workflow(String file) throws IOException {
        return repositoryFile(".github/workflows/" + file);
    }

    private static String repositoryFile(String file) throws IOException {
        return Files.readString(repositoryPath(file), StandardCharsets.UTF_8);
    }

    private static Path repositoryPath(String file) throws IOException {
        for (Path root = Path.of("").toAbsolutePath(); root != null; root = root.getParent()) {
            Path path = root.resolve(file);
            if (Files.isRegularFile(path)) return path;
        }
        throw new IOException("Repository file not found: " + file);
    }
}
