/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.benchmarks;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class BenchmarkWorkflowContractTest {
	private static final Pattern PUSH_PATH = Pattern.compile("(?m)^      - ['\"]?pom\\.xml['\"]?$");
	private static final Pattern SCOPE_JOB = Pattern.compile("(?ms)^  benchmark-scope:\\R(.*?)(?=^  \\S|\\z)");
	private static final Pattern SCOPE_COMMAND = Pattern.compile("(?m)^        run: \\|\\R((?:^ {10}.*\\R)+)");

	@TempDir Path temporary;

	@Test
	void changesToTheRootPomTriggerThePushWorkflow() throws IOException {
		String workflow = workflow();
		int push = workflow.indexOf("\n  push:\n");
		int pullRequest = workflow.indexOf("\n  pull_request:\n");
		assertTrue(push >= 0 && pullRequest > push, "Expected a benchmark push trigger");
		assertTrue(PUSH_PATH.matcher(workflow.substring(push, pullRequest)).find(), "Root POM must trigger a push run");
	}

	@ParameterizedTest
	@CsvSource({ "pom.xml, true", "renamed-pom.xml\\npom.xml, true", "sandbox-benchmarks/README.md, true",
			"unrelated/pom.xml, false", "pom.xml.bak, false" })
	@EnabledOnOs(OS.LINUX)
	void pullRequestScopeRecognizesOnlyBenchmarkPaths(String files, boolean expected)
			throws IOException, InterruptedException {
		var job = SCOPE_JOB.matcher(workflow());
		assertTrue(job.find(), "Expected the benchmark path check");
		var step = SCOPE_COMMAND.matcher(job.group(1));
		assertTrue(step.find(), "Expected the benchmark path command");
		Path command = Files.writeString(temporary.resolve("scope.sh"), step.group(1).stripIndent(), StandardCharsets.UTF_8);
		Path changedFiles = Files.writeString(temporary.resolve("files"), (files.replace("\\n", "\n") + "\n"), StandardCharsets.UTF_8);
		Path githubOutput = Files.createFile(temporary.resolve("outputs"));
		Path gh = Files.writeString(temporary.resolve("gh"), "#!/bin/bash\ncat -- \"$CHANGED_FILES\"\n", StandardCharsets.UTF_8);
		assertTrue(gh.toFile().setExecutable(true));

		ProcessBuilder builder = new ProcessBuilder("bash", "--noprofile", "--norc", "-e", "-o", "pipefail");
		builder.environment().putAll(Map.of("PATH", temporary + ":" + System.getenv("PATH"),
				"CHANGED_FILES", changedFiles.toString(), "GITHUB_EVENT_NAME", "pull_request",
				"GITHUB_OUTPUT", githubOutput.toString(), "GH_REPO", "owner/repo", "PR_NUMBER", "1"));
		Path log = temporary.resolve("console.log");
		Process process = builder.redirectInput(command.toFile()).redirectErrorStream(true)
				.redirectOutput(log.toFile()).start();
		try {
			assertTrue(process.waitFor(10, TimeUnit.SECONDS), "Path check did not terminate");
			assertEquals(0, process.exitValue(), Files.readString(log, StandardCharsets.UTF_8));
			assertEquals(expected ? "run=true\n" : "", Files.readString(githubOutput, StandardCharsets.UTF_8));
		} finally {
			if (process.isAlive()) {
				process.destroyForcibly();
			}
		}
	}

	private static String workflow() throws IOException {
		Path start = Path.of("").toAbsolutePath();
		for (Path root = start; root != null; root = root.getParent()) {
			Path candidate = root.resolve(".github/workflows/benchmark.yml");
			if (Files.isRegularFile(candidate)) {
				return Files.readString(candidate, StandardCharsets.UTF_8).replace("\r\n", "\n");
			}
		}
		throw new IOException("Cannot locate .github/workflows/benchmark.yml from " + start);
	}
}
