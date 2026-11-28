/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.math.tests;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;

/** The published 1.85.2 corpus is independent of the version in the active Eclipse target. */
enum BouncyCastleFixture {
    BINARY("sandbox.math.bc.jar", ".jar", "986b0fb92ec10e0c66b43e036ce0077e6150cfaecd1db9fb92b56672e157afe5"),
    SOURCES("sandbox.math.bc.sourceArchive", "-sources.jar", "b37ac84b1d5435ab7b8d166c16ab9f75e09f68f8ec50479bae433939b241b03f");

    private final String property;
    private final String artifactPath;
    private final String sha256;
    private Path resolved;

    BouncyCastleFixture(String property, String suffix, String sha256) {
        this.property = property;
        this.artifactPath = "org/bouncycastle/bcprov-jdk18on/1.85.2/bcprov-jdk18on-1.85.2" + suffix;
        this.sha256 = sha256;
    }

    synchronized Path path() throws Exception {
        String configured = System.getProperty(property);
        if (configured != null) return Path.of(configured);
        if (resolved != null) return resolved;
        Path defaultRepository = Path.of(System.getProperty("user.home"), ".m2", "repository");
        Path archive = Path.of(System.getProperty("maven.repo.local", defaultRepository.toString())).resolve(artifactPath);
        if (!Files.isRegularFile(archive)) {
            var connection = URI.create("https://repo.maven.apache.org/maven2/" + artifactPath).toURL().openConnection();
            connection.setConnectTimeout(15_000);
            connection.setReadTimeout(60_000);
            archive = Files.createTempFile("sandbox-bcprov-1.85.2-", ".jar");
            archive.toFile().deleteOnExit();
            try (var input = connection.getInputStream(); var output = Files.newOutputStream(archive)) {
                input.transferTo(output);
            }
        }
        String actual = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(archive)));
        if (!sha256.equals(actual)) throw new IOException("Unexpected SHA-256 for " + archive + ": " + actual);
        resolved = archive;
        return resolved;
    }
}
