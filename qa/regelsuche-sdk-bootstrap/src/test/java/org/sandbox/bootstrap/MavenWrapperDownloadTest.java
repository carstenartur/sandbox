/* SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.bootstrap;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

@EnabledOnOs(OS.LINUX)
class MavenWrapperDownloadTest {
    private static final String MAVEN_OUTPUT = "Maven wrapper fixture: --version";
    private static final String DISTRIBUTION = "apache-maven-3.9.16-bin.zip";
    private static final String REPOSITORY_PATH = "/org/apache/maven/apache-maven/3.9.16/" + DISTRIBUTION;
    private static final String ARCHIVE_URL = "https://archive.apache.org/dist/maven/maven-3/3.9.16/binaries/" + DISTRIBUTION;
    @TempDir Path temp;

    @ParameterizedTest
    @CsvSource({"wget, true", "curl, true", "wget, false", "curl, false"})
    void repositoryOverrideUsesMavenLayoutAndReusesTheVerifiedDistribution(String downloader, boolean archive) throws Exception {
        String distribution = archive ? ARCHIVE_URL : "https://repo.maven.apache.org/maven2" + REPOSITORY_PATH;
        try (var server = new DistributionServer(200);
                var fixture = fixture(downloader, server, false, distribution)) {
            var environment = Map.of("MVNW_REPOURL", server.baseUrl() + "/mirror");
            var first = fixture.run(environment);
            assertEquals(0, first.exitCode(), first.output());
            assertTrue(first.output().contains(MAVEN_OUTPUT), first.output());
            assertEquals(List.of("/mirror" + REPOSITORY_PATH), server.requestPaths);

            var cached = fixture.run(environment);
            assertEquals(0, cached.exitCode(), cached.output());
            assertTrue(cached.output().contains(MAVEN_OUTPUT), cached.output());
            assertEquals(1, server.requests.get(), "The repository override must retain its verified wrapper cache");
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"wget", "curl"})
    void archiveRepositoryOverrideStillRejectsChecksumMismatch(String downloader) throws Exception {
        try (var server = new DistributionServer(200);
                var fixture = fixture(downloader, server, true, ARCHIVE_URL)) {
            var result = fixture.run(Map.of("MVNW_REPOURL", server.baseUrl() + "/mirror"));
            assertEquals(List.of("/mirror" + REPOSITORY_PATH), server.requestPaths);
            assertEquals(1, result.exitCode(), result.output());
            assertTrue(result.output().contains("Failed to validate Maven distribution SHA-256"), result.output());
            assertFalse(result.output().contains(MAVEN_OUTPUT), result.output());
            fixture.assertNoInstalledMaven();
        }
    }

    @ParameterizedTest
    @CsvSource({"wget, 429", "wget, 503", "curl, 429", "curl, 503"})
    void retriesTransientHttpErrorsAndReusesTheVerifiedDistribution(String downloader, int status) throws Exception {
        try (var server = new DistributionServer(status, 200);
                var fixture = fixture(downloader, server, false)) {
            var first = fixture.run();
            assertEquals(0, first.exitCode(), first.output());
            assertTrue(first.output().contains(MAVEN_OUTPUT), first.output());
            assertEquals(2, server.requests.get());

            var cached = fixture.run();
            assertEquals(0, cached.exitCode(), cached.output());
            assertTrue(cached.output().contains(MAVEN_OUTPUT), cached.output());
            assertEquals(2, server.requests.get(), "The verified distribution must be reused without a request");
        }
    }

    @ParameterizedTest
    @CsvSource({"wget, 429", "wget, 503", "curl, 429", "curl, 503"})
    void persistentHttpErrorsStopAfterThreeAttemptsAndReportTheStatus(String downloader, int status) throws Exception {
        try (var server = new DistributionServer(status);
                var fixture = fixture(downloader, server, false)) {
            var result = fixture.run();
            assertEquals(1, result.exitCode(), result.output());
            assertEquals(3, server.requests.get(), result.output());
            assertTrue(result.output().contains(Integer.toString(status)), result.output());
            fixture.assertNoInstalledMaven();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"wget", "curl"})
    void doesNotRetryMissingDistributions(String downloader) throws Exception {
        try (var server = new DistributionServer(404);
                var fixture = fixture(downloader, server, false)) {
            var result = fixture.run();
            assertEquals(1, result.exitCode(), result.output());
            assertEquals(1, server.requests.get(), result.output());
            assertTrue(result.output().contains("404"), result.output());
            fixture.assertNoInstalledMaven();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"wget", "curl"})
    void rejectsChecksumMismatchAfterASuccessfulRetry(String downloader) throws Exception {
        try (var server = new DistributionServer(503, 200);
                var fixture = fixture(downloader, server, true)) {
            var result = fixture.run();
            assertEquals(1, result.exitCode(), result.output());
            assertEquals(2, server.requests.get(), result.output());
            assertTrue(result.output().contains("Failed to validate Maven distribution SHA-256"), result.output());
            assertFalse(result.output().contains(MAVEN_OUTPUT), result.output());
            fixture.assertNoInstalledMaven();
        }
    }

    @Test
    void supportsWgetWithoutGnuRetryOptions() throws Exception {
        try (var server = new DistributionServer(200);
                var fixture = fixture("wget", server, false)) {
            fixture.restrictWgetOptions();
            var result = fixture.run();
            assertEquals(0, result.exitCode(), result.output());
            assertTrue(result.output().contains(MAVEN_OUTPUT), result.output());
            assertEquals(1, server.requests.get());
        }
    }

    @Test
    void stillRejectsChecksumMismatchWithLimitedWget() throws Exception {
        try (var server = new DistributionServer(200);
                var fixture = fixture("wget", server, true)) {
            fixture.restrictWgetOptions();
            var result = fixture.run();
            assertEquals(1, result.exitCode(), result.output());
            assertEquals(1, server.requests.get(), result.output());
            assertTrue(result.output().contains("Failed to validate Maven distribution SHA-256"), result.output());
            fixture.assertNoInstalledMaven();
        }
    }

    private WrapperFixture fixture(String downloader, DistributionServer server, boolean wrongChecksum) throws Exception {
        return fixture(downloader, server, wrongChecksum, server.baseUrl() + "/apache-maven-fixture-bin.zip");
    }

    private WrapperFixture fixture(String downloader, DistributionServer server, boolean wrongChecksum,
            String distributionUrl) throws Exception {
        Path downloaderPath = Path.of("/usr/bin", downloader);
        assumeTrue(Files.isExecutable(downloaderPath), "Requires the real " + downloader + " executable");
        Path project = Files.createDirectory(temp.resolve("wrapper project"));
        Files.copy(Path.of("../../mvnw"), project.resolve("mvnw"));
        Path properties = Files.createDirectories(project.resolve(".mvn/wrapper")).resolve("maven-wrapper.properties");
        String checksum = wrongChecksum ? "0".repeat(64)
                : HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(server.distribution));
        Files.writeString(properties, "distributionUrl=" + distributionUrl
                + "\ndistributionSha256Sum=" + checksum + "\n", StandardCharsets.UTF_8);

        // Select one real downloader without replacing either downloader with a test script.
        Path commands = Files.createDirectory(temp.resolve("commands"));
        Files.createSymbolicLink(commands.resolve(downloader), downloaderPath);
        for (String command : List.of("uname", "dirname", "basename", "tr", "mktemp", "mkdir", "rm",
                "sha256sum", "unzip", "mv", "chmod", "ls")) {
            Files.createSymbolicLink(commands.resolve(command), Path.of("/usr/bin", command));
        }
        return new WrapperFixture(project, commands, temp.resolve("maven user home"));
    }

    private record WrapperFixture(Path project, Path commands, Path cache) implements AutoCloseable {
        void restrictWgetOptions() throws IOException {
            Path wget = commands.resolve("wget");
            Files.delete(wget);
            // BusyBox is not required by the test environment. This option-checking adapter
            // rejects GNU-only options, then delegates the actual HTTP download to real wget.
            Files.writeString(wget, """
                    #!/bin/sh
                    for argument do
                      case "$argument" in
                        --no-verbose|--waitretry=*|--retry-on-http-error=*)
                          printf '%s\\n' "limited wget: unsupported option $argument" >&2
                          exit 2
                          ;;
                      esac
                    done
                    exec /usr/bin/wget "$@"
                    """);
            assertTrue(wget.toFile().setExecutable(true));
        }

        Result run() throws Exception {
            return run(Map.of());
        }

        Result run(Map<String, String> overrides) throws Exception {
            Path output = Files.createTempFile(project, "wrapper-", ".log");
            var builder = new ProcessBuilder("/bin/sh", project.resolve("mvnw").toString(), "--version")
                    .directory(project.toFile()).redirectErrorStream(true).redirectOutput(output.toFile());
            var environment = builder.environment();
            environment.put("PATH", commands.toString());
            environment.put("MAVEN_USER_HOME", cache.toString());
            environment.put("NO_PROXY", "127.0.0.1");
            environment.put("no_proxy", "127.0.0.1");
            for (String name : List.of("MVNW_USERNAME", "MVNW_PASSWORD", "MVNW_REPOURL", "MVNW_VERBOSE")) {
                environment.remove(name);
            }
            environment.putAll(overrides);
            Process process = builder.start();
            try {
                assertTrue(process.waitFor(30, TimeUnit.SECONDS), "Wrapper did not finish: " + Files.readString(output));
                return new Result(process.exitValue(), Files.readString(output));
            } finally {
                if (process.isAlive()) process.destroyForcibly().waitFor(5, TimeUnit.SECONDS);
            }
        }

        void assertNoInstalledMaven() throws IOException {
            try (var files = Files.walk(cache)) {
                assertFalse(files.anyMatch(path -> path.getFileName().toString().equals("mvn")),
                        "A failed download must not be installed in the wrapper cache");
            }
        }

        @Override
        public void close() throws IOException {
            // Remove our command links before JUnit checks for links outside its temporary directory.
            try (var links = Files.list(commands)) {
                for (Path link : links.toList()) Files.delete(link);
            }
        }
    }

    private record Result(int exitCode, String output) {}

    private static final class DistributionServer implements AutoCloseable {
        final AtomicInteger requests = new AtomicInteger();
        final List<String> requestPaths = new CopyOnWriteArrayList<>();
        final HttpServer server;
        final byte[] distribution;

        DistributionServer(int... statuses) throws IOException {
            var bytes = new ByteArrayOutputStream();
            try (var zip = new ZipOutputStream(bytes)) {
                zip.putNextEntry(new ZipEntry("apache-maven-fixture/bin/mvn"));
                zip.write("#!/bin/sh\nprintf 'Maven wrapper fixture: %s\\n' \"$*\"\n".getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
            distribution = bytes.toByteArray();
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/", exchange -> {
                String path = exchange.getRequestURI().getPath();
                requestPaths.add(path);
                int status = statuses[Math.min(requests.getAndIncrement(), statuses.length - 1)];
                if (!path.equals("/apache-maven-fixture-bin.zip") && !path.equals("/mirror" + REPOSITORY_PATH)) {
                    status = 404;
                }
                byte[] body = status == 200 ? distribution : ("HTTP " + status).getBytes(StandardCharsets.UTF_8);
                try (exchange) {
                    exchange.sendResponseHeaders(status, body.length);
                    exchange.getResponseBody().write(body);
                }
            });
            server.start();
        }

        String baseUrl() {
            return "http://127.0.0.1:" + server.getAddress().getPort();
        }

        @Override
        public void close() {
            server.stop(0);
        }
    }
}
