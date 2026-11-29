/*******************************************************************************
 * Copyright (c) 2026 Carsten Hammer.
 *
 * This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License 2.0
 * which accompanies this distribution, and is available at
 * https://www.eclipse.org/legal/epl-2.0/
 *
 * SPDX-License-Identifier: EPL-2.0
 *
 * Contributors:
 *     Carsten Hammer
 *******************************************************************************/
package org.sandbox.mining.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MiningCliDiagnosticsTest {
	@TempDir
	Path tempDir;

	@Test
	void reportsInvalidConfigurationWithoutQuotingItsContents() throws Exception {
		Path config = tempDir.resolve("config.yml");
		Files.writeString(config, "repositories: [https://example.invalid/repo?marker=demo-only\n",
				StandardCharsets.UTF_8);
		String error = invoke(1, "--config", config.toString());
		assertTrue(error.contains("YAML in --config at line"));
		assertFalse(error.contains("demo-only"));
		assertFalse(error.contains("example.invalid"));
	}

	@Test
	void namesMissingInputAndOptionWithoutDumpingPathsOrStackFrames() throws Exception {
		String error = invoke(1, "--strict-netbeans", "--config", tempDir.resolve("missing-demo-only.yml").toString());
		assertTrue(error.contains("input file not found"));
		assertFalse(error.contains("demo-only"));
		assertTrue(invoke(1, "--config").contains("Option --config requires a value"));
	}

	@Test
	void reportsNumberRequirementsWithoutEchoingInvalidValues() throws Exception {
		assertThrows(NumberFormatException.class, () -> new MiningCli().run(new String[] { "--batch-size", "demo-only" }));
		String error = invoke(1, "--batch-size", "demo-only");
		assertTrue(error.contains("--batch-size requires an integer"));
		assertFalse(error.contains("demo-only"));
		assertTrue(invoke(1, "--commits-per-request", "0").contains("--commits-per-request must be >= 1"));
	}

	private static String invoke(int expectedExit, String... args) {
		var bytes = new ByteArrayOutputStream();
		try (var errors = new PrintStream(bytes, true, StandardCharsets.UTF_8)) {
			int actualExit = MiningCli.execute(args, errors);
			String error = bytes.toString(StandardCharsets.UTF_8);
			assertEquals(expectedExit, actualExit, error);
			assertFalse(error.contains("\tat org.sandbox."), error);
			return error;
		}
	}
}
