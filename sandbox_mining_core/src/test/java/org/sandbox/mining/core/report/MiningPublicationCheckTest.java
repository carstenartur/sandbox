/*******************************************************************************
 * Copyright (c) 2026 Carsten Hammer.
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0, available at
 * https://www.eclipse.org/legal/epl-2.0/
 * SPDX-License-Identifier: EPL-2.0
 *******************************************************************************/
package org.sandbox.mining.core.report;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class MiningPublicationCheckTest {
	@TempDir Path directory;
	private static final String MARKER = "synthetic-marker"; //$NON-NLS-1$
	private static final String REPO = "https://git.example:8443/team/r%40b.git"; //$NON-NLS-1$
	private static final String PRIVATE = "https://" + MARKER + "@git.example/repo.git"; //$NON-NLS-1$ //$NON-NLS-2$
	private final ByteArrayOutputStream errors = new ByteArrayOutputStream();

	private boolean check(String... args) {
		try (var out = new PrintStream(errors, true, StandardCharsets.UTF_8)) {
			return MiningPublicationCheck.check(args, Map.of("INPUT", PRIVATE)::get, out);
		}
	}

	@Test
	void checksEachSupportedProvenanceFieldAndPreservesValidBytes() throws IOException {
		Map<String, String> formats = Map.of(
				"--config", "mining:\n  repositories:\n    - url: '%s'\n", //$NON-NLS-1$ //$NON-NLS-2$
				"--candidate", "[{\"sourceRepo\":\"%s\"}]", //$NON-NLS-1$ //$NON-NLS-2$
				"--fixture", "{\"sourceRepo\":\"%s\"}", //$NON-NLS-1$ //$NON-NLS-2$
				"--evaluations", "[{\"repoUrl\":\"%s\"}]", //$NON-NLS-1$ //$NON-NLS-2$
				"--statistics", "{\"perRepository\":{\"%s\":{}}}", //$NON-NLS-1$ //$NON-NLS-2$
				"--state", "{\"repositories\":{\"%s\":{}}}"); //$NON-NLS-1$ //$NON-NLS-2$
		Path file = directory.resolve("data"); //$NON-NLS-1$
		for (var format : formats.entrySet()) {
			String valid = format.getValue().formatted(REPO);
			Files.writeString(file, valid, StandardCharsets.UTF_8);
			assertTrue(check(format.getKey(), file.toString()), format.getKey());
			assertEquals(valid, Files.readString(file, StandardCharsets.UTF_8));
			Files.writeString(file, format.getValue().formatted(PRIVATE), StandardCharsets.UTF_8);
			assertFalse(check(format.getKey(), file.toString()), format.getKey());
		}
		assertFalse(errors.toString(StandardCharsets.UTF_8).contains(MARKER));
	}

	@ParameterizedTest
	@ValueSource(strings = {"HTTPS://synthetic-marker:pwd@repo.example/path", "http://repo.example/path?synthetic-marker",
			"https://repo.example/path#synthetic-marker", "https://synthetic-marker@host_name/repo",
			"https://repo.example/path?", "https://repo.example/path#", "https://[bad-synthetic-marker",
			"https://:443/project.git", "https://host.example:invalid/project.git"})
	void rejectsPrivateComponentsAndMalformedHttpOriginsWithoutEcho(String repo) throws IOException {
		Path file = Files.writeString(directory.resolve("origin.json"), ("{\"sourceRepo\":\"" + repo + "\"}"),
				StandardCharsets.UTF_8);
		assertFalse(check("--candidate", file.toString()));
		assertFalse(errors.toString(StandardCharsets.UTF_8).contains(repo));
		assertFalse(errors.toString(StandardCharsets.UTF_8).contains(MARKER));
	}

	@Test
	void allowsOtherRepositoryIdentifiersAndDoesNotInspectExamplesOrDescriptions() throws IOException {
		Path file = Files.writeString(directory.resolve("report.json"), """
				[{"repoUrl":"urn:example:local","description":"PRIVATE"},
				 {"repoUrl":"file:///data/repository","example":{"repoUrl":"PRIVATE"}},
				 {"repoUrl":"https://git.example/r%3F%23.git"}, {"repoUrl":null}, {}]
				""".replace("PRIVATE", PRIVATE), StandardCharsets.UTF_8);
		assertTrue(check("--evaluations", file.toString()));
	}

	@Test
	void checksEveryOccurrenceAndStopsPublicationOnInvalidOrMissingInputs() throws IOException {
		Path file = directory.resolve("input.json");
		Files.writeString(file, ("{\"sourceRepo\":\"" + PRIVATE + "\",\"sourceRepo\":\"" + REPO + "\"}"),
				StandardCharsets.UTF_8);
		assertFalse(check("--candidate", file.toString()));
		Files.writeString(file, ("mining:\n  repositories:\n    - url: '" + PRIVATE + "'\n      url: '" + REPO + "'"),
				StandardCharsets.UTF_8);
		assertFalse(check("--config", file.toString()));
		Files.writeString(file, "{\"sourceRepo\":{}}", StandardCharsets.UTF_8);
		assertFalse(check("--fixture", file.toString()));
		Files.writeString(file, ("{\"sourceRepo\":\"" + REPO + "\"} trailing-" + MARKER), StandardCharsets.UTF_8);
		assertFalse(check("--candidate", file.toString()));
		Files.writeString(file, "[{}]", StandardCharsets.UTF_8);
		assertFalse(check("--evaluations", file.toString(), "--state", directory.resolve(MARKER).toString()));
		assertFalse(check("--repo-url-env", "INPUT"));
		assertFalse(check("--repo-url-env", "ABSENT"));
		assertFalse(check());
		assertFalse(check("--" + MARKER, file.toString()));
		assertFalse(errors.toString(StandardCharsets.UTF_8).contains(MARKER));
	}

	@Test
	void directoryAcceptsOnlyRegularIndividualCandidateFiles() throws IOException {
		Path file = Files.writeString(directory.resolve("legacy-candidate.json"), ("{\"sourceRepo\":\"" + REPO + "\"}"),
				StandardCharsets.UTF_8);
		assertTrue(check("--candidate-dir", directory.toString()));
		Files.writeString(file, ("{\"sourceRepo\":\"" + PRIVATE + "\"}"), StandardCharsets.UTF_8);
		assertFalse(check("--candidate-dir", directory.toString()));
		Files.writeString(file, "[]", StandardCharsets.UTF_8);
		assertFalse(check("--candidate-dir", directory.toString()));
		Files.writeString(file, "{}", StandardCharsets.UTF_8);
		Path other = Files.writeString(directory.resolve("unrelated.txt"), MARKER, StandardCharsets.UTF_8);
		assertFalse(check("--candidate-dir", directory.toString()));
		Files.delete(other);
		Files.createDirectory(directory.resolve("nested-candidate.json"));
		assertFalse(check("--candidate-dir", directory.toString()));
		assertFalse(errors.toString(StandardCharsets.UTF_8).contains(MARKER));
	}

	@Test
	void allowsNullStateAndStatisticsMapsAndChecksOriginsEvenWhenTheValueIsNull() throws IOException {
		Path file = directory.resolve("report.json");
		for (var entry : Map.of("--state", "repositories", "--statistics", "perRepository").entrySet()) {
			String prefix = "{\"" + entry.getValue() + "\":";
			Files.writeString(file, (prefix + "null}"), StandardCharsets.UTF_8);
			assertTrue(check(entry.getKey(), file.toString()));
			Files.writeString(file, (prefix + "{\"" + REPO + "\":null}}"), StandardCharsets.UTF_8);
			assertTrue(check(entry.getKey(), file.toString()));
			Files.writeString(file, (prefix + "{\"" + PRIVATE + "\":null}}"), StandardCharsets.UTF_8);
			assertFalse(check(entry.getKey(), file.toString()));
			for (String invalid : List.of("[]", "42", "\"string\"")) {
				Files.writeString(file, (prefix + invalid + "}"), StandardCharsets.UTF_8);
				assertFalse(check(entry.getKey(), file.toString()));
			}
		}
		Files.writeString(file, "{\"summary\":{\"repositories\":null}}", StandardCharsets.UTF_8);
		assertFalse(check("--triage-report", file.toString()));
		assertFalse(errors.toString(StandardCharsets.UTF_8).contains(MARKER));
	}

	@Test
	void checksLegacySummaryMatchesAndErrorKeys() throws IOException {
		Path file = directory.resolve("report.json");
		String format = "{\"summary\":{\"repositories\":{\"%s\":{}}},\"matches\":[{\"repository\":\"%s\"}],"
				+ "\"errors\":{\"%s\":\"message\"}}";
		Files.writeString(file, format.formatted(REPO, REPO, REPO), StandardCharsets.UTF_8);
		assertTrue(check("--triage-report", file.toString()));
		for (String invalid : new String[] {format.formatted(PRIVATE, REPO, REPO), format.formatted(REPO, PRIVATE, REPO),
				format.formatted(REPO, REPO, PRIVATE)}) {
			Files.writeString(file, invalid, StandardCharsets.UTF_8);
			assertFalse(check("--triage-report", file.toString()));
		}
		assertFalse(errors.toString(StandardCharsets.UTF_8).contains(MARKER));
	}
}
