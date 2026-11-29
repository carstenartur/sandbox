/*******************************************************************************
 * Copyright (c) 2026 Carsten Hammer.
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0, available at
 * https://www.eclipse.org/legal/epl-2.0/
 * SPDX-License-Identifier: EPL-2.0
 *******************************************************************************/
package org.sandbox.mining.core.report;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

import com.google.gson.Strictness;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;

/** Checks repository origins in records that the mining workflows publish. */
public final class MiningPublicationCheck {
	private static final Set<String> OPTIONS = Set.of("--config", "--candidate", "--candidate-dir", "--fixture", //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
			"--evaluations", "--statistics", "--state", "--triage-report", "--repo-url-env"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$ //$NON-NLS-5$

	private MiningPublicationCheck() {
	}

	public static void main(String[] args) {
		if (!check(args, System::getenv, System.err)) {
			System.exit(1);
		}
	}

	static boolean check(String[] args, Function<String, String> environment, PrintStream errors) {
		if (args.length == 0 || args.length % 2 != 0) {
			errors.println("Expected one or more pairs of a mining publication option and its input."); //$NON-NLS-1$
			return false;
		}
		for (int i = 0; i < args.length; i += 2) {
			String option = args[i];
			if (!OPTIONS.contains(option)) {
				errors.println("Unknown mining publication option."); //$NON-NLS-1$
				return false;
			}
			String value = args[i + 1];
			try {
				switch (option) {
				case "--repo-url-env" -> { //$NON-NLS-1$
					String origin = environment.apply(value);
					if (origin == null) {
						throw new IllegalArgumentException();
					}
					checkOrigin(origin);
				}
				case "--candidate-dir" -> checkCandidateDirectory(Path.of(value)); //$NON-NLS-1$
				default -> checkFile(option, Path.of(value));
				}
			} catch (IOException | RuntimeException ex) {
				// Parser diagnostics and file names can contain the original repository credentials.
				errors.println("Invalid mining publication input for " + option //$NON-NLS-1$
						+ ". HTTP(S) repository origins require a host and must omit user information, query, and fragment."); //$NON-NLS-1$
				return false;
			}
		}
		return true;
	}

	private static void checkOrigin(String value) {
		String origin = value.strip();
		if (!origin.regionMatches(true, 0, "https:", 0, 6) && !origin.regionMatches(true, 0, "http:", 0, 5)) { //$NON-NLS-1$ //$NON-NLS-2$
			return;
		}
		URI uri = URI.create(origin);
		if (uri.getHost() == null || uri.getRawUserInfo() != null || uri.getRawQuery() != null
				|| uri.getRawFragment() != null) {
			throw new IllegalArgumentException();
		}
	}

	private static void checkCandidateDirectory(Path directory) throws IOException {
		if (!Files.isDirectory(directory, NOFOLLOW_LINKS)) {
			throw new IOException();
		}
		try (var entries = Files.newDirectoryStream(directory)) {
			for (Path entry : entries) {
				Path name = entry.getFileName();
				if (name == null || !name.toString().endsWith("-candidate.json")) { //$NON-NLS-1$
					throw new IOException();
				}
				// Each staged candidate is a single object, just like a permanent fixture.
				checkFile("--fixture", entry); //$NON-NLS-1$
			}
		}
	}

	private static void checkFile(String option, Path path) throws IOException {
		if (!Files.isRegularFile(path, NOFOLLOW_LINKS)) {
			throw new IOException();
		}
		try (var input = Files.newInputStream(path, NOFOLLOW_LINKS);
				var reader = new InputStreamReader(input, StandardCharsets.UTF_8.newDecoder())) {
			if ("--config".equals(option)) { //$NON-NLS-1$
				LoaderOptions settings = new LoaderOptions();
				settings.setAllowDuplicateKeys(false);
				Map<?, ?> root = new Yaml(new SafeConstructor(settings)).load(reader);
				Map<?, ?> mining = root == null ? null : (Map<?, ?>) root.get("mining"); //$NON-NLS-1$
				if (mining == null || mining.get("repositories") == null) { //$NON-NLS-1$
					return;
				}
				for (Object repo : (Iterable<?>) mining.get("repositories")) { //$NON-NLS-1$
					checkOrigin((String) ((Map<?, ?>) repo).get("url")); //$NON-NLS-1$
				}
				return;
			}
			try (var json = new JsonReader(reader)) {
				json.setStrictness(Strictness.STRICT);
				checkJson(option, json);
				if (json.peek() != JsonToken.END_DOCUMENT) {
					throw new IOException();
				}
			}
		}
	}

	@FunctionalInterface
	private interface FieldCheck {
		void read(JsonReader json) throws IOException;
	}

	private static void checkJson(String option, JsonReader json) throws IOException {
		switch (option) {
		case "--candidate", "--fixture" -> { //$NON-NLS-1$ //$NON-NLS-2$
			var fields = Map.<String, FieldCheck>of("sourceRepo", MiningPublicationCheck::readOrigin); //$NON-NLS-1$
			if ("--candidate".equals(option) && json.peek() == JsonToken.BEGIN_ARRAY) { //$NON-NLS-1$
				readRecords(json, fields);
			} else {
				readObject(json, fields);
			}
		}
		case "--evaluations" -> readRecords(json, Map.of("repoUrl", MiningPublicationCheck::readOrigin)); //$NON-NLS-1$ //$NON-NLS-2$
		case "--statistics" -> readObject(json, Map.of("perRepository", MiningPublicationCheck::readOptionalRepositoryKeys)); //$NON-NLS-1$ //$NON-NLS-2$
		case "--state" -> readObject(json, Map.of("repositories", MiningPublicationCheck::readOptionalRepositoryKeys)); //$NON-NLS-1$ //$NON-NLS-2$
		case "--triage-report" -> readObject(json, Map.of( //$NON-NLS-1$
				"summary", summary -> readObject(summary, Map.of("repositories", MiningPublicationCheck::readRepositoryKeys)), //$NON-NLS-1$ //$NON-NLS-2$
				"matches", matches -> readRecords(matches, Map.of("repository", MiningPublicationCheck::readOrigin)), //$NON-NLS-1$ //$NON-NLS-2$
				"errors", MiningPublicationCheck::readRepositoryKeys)); //$NON-NLS-1$
		default -> throw new IllegalArgumentException();
		}
	}

	private static void readOrigin(JsonReader json) throws IOException {
		if (json.peek() == JsonToken.NULL) {
			json.nextNull();
		} else if (json.peek() == JsonToken.STRING) {
			checkOrigin(json.nextString());
		} else {
			throw new IOException();
		}
	}

	private static void readOptionalRepositoryKeys(JsonReader json) throws IOException {
		if (json.peek() == JsonToken.NULL) {
			json.nextNull();
		} else {
			readRepositoryKeys(json);
		}
	}

	private static void readRepositoryKeys(JsonReader json) throws IOException {
		json.beginObject();
		while (json.hasNext()) {
			checkOrigin(json.nextName());
			json.skipValue();
		}
		json.endObject();
	}

	private static void readRecords(JsonReader json, Map<String, FieldCheck> fields) throws IOException {
		json.beginArray();
		while (json.hasNext()) {
			readObject(json, fields);
		}
		json.endArray();
	}

	private static void readObject(JsonReader json, Map<String, FieldCheck> fields) throws IOException {
		json.beginObject();
		while (json.hasNext()) {
			FieldCheck check = fields.get(json.nextName());
			if (check == null) {
				json.skipValue();
			} else {
				check.read(json);
			}
		}
		json.endObject();
	}
}
