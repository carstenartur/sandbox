/* SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.triggerpattern.test.policy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.xpath.XPathFactory;
import javax.xml.xpath.XPathNodes;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.w3c.dom.Document;
import org.w3c.dom.Node;

/** Guards native quality evidence against lifecycle and standalone-entrypoint gaps. */
@SuppressWarnings("nls")
public class NativeJavaQualityLifecycleContractTest {

	private static final String STANDALONE_PARENT = "qa/quality-parent/pom.xml";
	private static final List<String> QUALITY_PARENTS = List.of("pom.xml", STANDALONE_PARENT);
	private static final List<String> STANDALONE_MODULES = List.of("qa/regelsuche-sdk-bootstrap",
			"sandbox_oomph", "qa/math-optimization", "qa/upstream-cleanups", "qa/upstream-css-cleanups");

	@Test
	void standaloneEntrypointsInheritNativeGatesWithoutLoadingTheTychoReactor() throws Exception {
		for (String module : STANDALONE_MODULES) {
			Document pom = xml(module + "/pom.xml");
			assertEquals("sandbox-quality-parent", value(pom, "/project/parent/artifactId"), module);
			Path parent = root().resolve(module).resolve(value(pom, "/project/parent/relativePath")).normalize();
			assertEquals(root().resolve(STANDALONE_PARENT), parent, module);
		}
		Document parent = xml(STANDALONE_PARENT);
		assertEquals("pom", value(parent, "/project/packaging"));
		assertEquals("0", value(parent, "count(/project/parent | /project/build/extensions)"),
				"Standalone checks must not bootstrap the Eclipse target platform");
	}

	@Test
	void strictSpotbugsIncludesTestsAndCannotInheritLegacySkipOrFilters() throws Exception {
		for (String file : QUALITY_PARENTS) {
			Document pom = xml(file);
			String execution = execution("spotbugs-maven-plugin", "quality-report");
			assertEquals("verify", value(pom, execution + "/phase"), file);
			assertEquals("spotbugs", value(pom, execution + "/goals/goal"), file);
			String config = execution + "/configuration";
			assertEquals("override", value(pom, config + "/@combine.self"), file);
			assertEquals("false", value(pom, config + "/skip"), "Legacy -Dspotbugs.skip=true must not remove strict evidence: " + file);
			assertEquals("true", value(pom, config + "/includeTests"), file);
			assertEquals("Low", value(pom, config + "/threshold"), file);
			assertEquals("Max", value(pom, config + "/effort"), file);
			assertEquals("true", value(pom, config + "/failOnError"), file);
			assertEquals("quality-spotbugs.xml", value(pom, config + "/spotbugsXmlOutputFilename"), file);
			assertEquals("0", value(pom, "count(" + config + "/excludeFilterFile | " + config
					+ "/omitVisitors | " + config + "/onlyAnalyze)"), file);
			assertEquals(Set.of("findsecbugs-plugin", "sb-contrib"), values(pom, config + "/plugins/plugin/artifactId"), file);
		}
	}

	@Test
	void checkstyleAlwaysProducesFreshXmlForProductionTestsAndGeneratedInputs() throws Exception {
		for (String file : QUALITY_PARENTS) {
			Document pom = xml(file);
			String execution = execution("maven-checkstyle-plugin", "quality-checkstyle");
			assertEquals("verify", value(pom, execution + "/phase"), file);
			assertEquals("check", value(pom, execution + "/goals/goal"), file);
			String config = plugin("maven-checkstyle-plugin") + "/configuration";
			assertEquals("true", value(pom, config + "/includeTestSourceDirectory"), file);
			assertEquals("false", value(pom, config + "/excludeGeneratedSources"), file);
			assertEquals("true", value(pom, config + "/failOnViolation"), file);
			assertEquals("info", value(pom, config + "/violationSeverity"), file);
			assertEquals("0", value(pom, config + "/maxAllowedViolations"), file);
			assertEquals("xml", value(pom, config + "/outputFileFormat"), file);
			assertEquals("${project.build.directory}/checkstyle-result.xml", value(pom, config + "/outputFile"), file);
			assertEquals("false", value(pom, execution + "/configuration/skip"), file);
			assertEquals("false", value(pom, execution + "/configuration/skipExec"), file);
		}
	}

	@Test
	void qualityGateAlwaysVerifiesUsingTheEffectiveMavenRepository() throws Exception {
		for (String file : QUALITY_PARENTS) {
			Document pom = xml(file);
			String execution = execution("exec-maven-plugin", "quality-gate");
			assertEquals("verify", value(pom, execution + "/phase"), file);
			assertEquals("exec", value(pom, execution + "/goals/goal"), file);
			String config = execution + "/configuration";
			assertEquals("override", value(pom, config + "/@combine.self"), file);
			assertEquals("false", value(pom, config + "/skip"), file);
			assertEquals("${java.home}/bin/java", value(pom, config + "/executable"), file);
			assertEquals("-Dmaven.repo.local=${settings.localRepository}", value(pom, config + "/arguments/argument[1]"), file);
			assertEquals("${quality.root}/qa/code-quality/src/main/java/org/sandbox/quality/QualityGate.java",
					value(pom, config + "/arguments/argument[2]"), file);
			assertEquals("verify", value(pom, config + "/arguments/argument[3]"),
					"Normal verification must not accept an inventory/baseline-update property: " + file);
		}
	}

	@Test
	void restrictedQaSourcesRemainCoveredWithoutScanningUncompiledFixtures() throws Exception {
		for (String module : List.of("qa/math-optimization", "qa/upstream-cleanups", "qa/upstream-css-cleanups")) {
			Document pom = xml(module + "/pom.xml");
			String compiler = plugin("maven-compiler-plugin") + "/configuration";
			Set<String> compiled = values(pom, compiler + "/includes/include | " + compiler + "/testIncludes/testInclude");
			String includes = value(pom, plugin("maven-checkstyle-plugin") + "/configuration/includes");
			Set<String> checked = new LinkedHashSet<>(Arrays.asList(includes.split(",")));
			assertTrue(checked.containsAll(compiled), module + " must check all selected main and test sources");
			assertFalse(checked.contains("**/*.java"), module + " must not scan unrelated repository fixture sources");
			if (module.equals("qa/math-optimization")) {
				assertTrue(checked.contains("**/jmh_generated/**/*.java"), "Generated benchmark inputs remain checked");
			}
		}
	}

	@Test
	void specializedMathRecompilationDoesNotOverwriteCompleteDefaultReports() throws Exception {
		Document pom = xml("qa/math-optimization/pom.xml");
		for (String id : List.of("guarded-root-strict-main", "guarded-root-strict-tests")) {
			String config = execution("maven-compiler-plugin", id) + "/configuration";
			assertEquals("override", value(pom, config + "/compilerArgs/@combine.self"), id);
			assertEquals(Set.of("-Xlint:all", "-Werror"), values(pom, config + "/compilerArgs/arg"), id);
			assertEquals("true", value(pom, config + "/failOnWarning"), id);
		}
	}

	@ParameterizedTest
	@ValueSource(strings = { "qa/quality-parent", "qa/math-optimization", "qa/upstream-cleanups", "qa/upstream-css-cleanups" })
	void standaloneQualityChangesTriggerMainPushVerification(String directory) throws Exception {
		String workflow = Files.readString(root().resolve(".github/workflows/maven.yml"), StandardCharsets.UTF_8);
		String push = workflow.substring(workflow.indexOf("  push:"), workflow.indexOf("  pull_request:"));
		assertTrue(push.contains("- '" + directory + "/**'"), directory + " changes must trigger main verification");
	}

	@ParameterizedTest
	@EnabledOnOs(OS.LINUX)
	@ValueSource(strings = { "qa/quality-parent/checkstyle.xml", "qa/quality-parent/README.md",
			"qa/math-optimization/src/main/java/Changed.java", "qa/math-optimization/src/test/java/ChangedTest.java",
			"qa/upstream-cleanups/src/test/java/ChangedTest.java", "qa/upstream-css-cleanups/src/test/java/ChangedTest.java" })
	void standaloneChangesCannotSkipTheRequiredMavenBuild(String changedPath) throws Exception {
		String workflow = Files.readString(root().resolve(".github/workflows/maven.yml"), StandardCharsets.UTF_8);
		var scope = Pattern.compile("(?s)case \"\\$path\" in\\R.*?esac").matcher(workflow);
		assertTrue(scope.find(), "The required Maven job must retain its path classifier");
		String script = "path=$1\nrelevant=false\n" + scope.group() + "\nprintf '%s' \"$relevant\"";
		Process process = new ProcessBuilder("bash", "--noprofile", "--norc", "-c", script,
				"maven-scope-test", changedPath).redirectErrorStream(true).start();
		try {
			assertTrue(process.waitFor(10, TimeUnit.SECONDS), "Maven path classification did not finish");
			String result;
			try (var output = process.getInputStream()) {
				result = new String(output.readAllBytes(), StandardCharsets.UTF_8);
			}
			assertEquals(0, process.exitValue(), result);
			assertEquals("true", result, changedPath);
		} finally {
			if (process.isAlive()) process.destroyForcibly();
		}
	}

	@Test
	@EnabledOnOs(OS.LINUX)
	void requiredMavenChecksAllStandaloneQaWithoutSkippingTestCompilation(@TempDir Path temporary) throws Exception {
		String workflow = Files.readString(root().resolve(".github/workflows/maven.yml"), StandardCharsets.UTF_8);
		var step = Pattern.compile("(?ms)^      - name: Verify standalone QA Java quality\\R(.*?)(?=^      - |^  [a-zA-Z]|\\z)")
				.matcher(workflow);
		assertTrue(step.find(), "The required Maven build must verify all standalone QA Java sources");
		String marker = "        run: |\n";
		int scriptStart = step.group(1).indexOf(marker);
		assertTrue(scriptStart >= 0, "Standalone verification must expose its Maven commands");
		String script = step.group(1).substring(scriptStart + marker.length()).replaceAll("(?m)^ {10}", "");
		Path invocations = temporary.resolve("maven-invocations.txt");
		Path wrapper = temporary.resolve("mvnw");
		Files.writeString(wrapper, """
				#!/bin/sh
				printf '%s\\n' --invocation-- "$@" >> "$MAVEN_INVOCATIONS"
				exit "${MAVEN_PROBE_EXIT:-0}"
				""", StandardCharsets.UTF_8);
		Files.setPosixFilePermissions(wrapper, PosixFilePermissions.fromString("rwx------"));
		assertEquals(0, runStandaloneStep(temporary, invocations, script, "0"));
		List<List<String>> calls = new ArrayList<>();
		for (String argument : Files.readAllLines(invocations, StandardCharsets.UTF_8)) {
			if (argument.equals("--invocation--")) calls.add(new ArrayList<>());
			else calls.getLast().add(argument);
		}
		assertEquals(3, calls.size(), "Each standalone QA entrypoint must have its own clean verification");
		Set<String> checked = new LinkedHashSet<>();
		for (List<String> call : calls) {
			assertTrue(call.contains("--batch-mode") && call.contains("--no-transfer-progress"), call.toString());
			assertTrue(call.contains("--update-snapshots"), "Retry cached missing releases while retaining resolved artifacts: " + call);
			assertTrue(call.contains("-f") && call.contains("clean") && call.contains("verify"), call.toString());
			checked.add(call.get(call.indexOf("-f") + 1));
			assertEquals(Set.of("-DskipTests", "-Dskip.installnodenpm=true", "-Dskip.npm=true"),
					new LinkedHashSet<>(call.stream().filter(argument -> argument.startsWith("-D")).toList()),
					"Only test execution and optional frontend setup may be skipped; compiler and quality gates stay active");
		}
		assertEquals(Set.of("qa/math-optimization/pom.xml", "qa/upstream-cleanups/pom.xml",
				"qa/upstream-css-cleanups/pom.xml"), checked);
		assertEquals(7, runStandaloneStep(temporary, invocations, script, "7"),
				"A failing standalone quality gate must fail the required Maven job");
	}

	private static int runStandaloneStep(Path directory, Path invocations, String script, String exitCode) throws Exception {
		ProcessBuilder builder = new ProcessBuilder("bash", "--noprofile", "--norc", "-c", script).directory(directory.toFile());
		builder.environment().put("MAVEN_INVOCATIONS", invocations.toString());
		builder.environment().put("MAVEN_PROBE_EXIT", exitCode);
		builder.redirectErrorStream(true).redirectOutput(directory.resolve("step-output.txt").toFile());
		Process process = builder.start();
		try {
			assertTrue(process.waitFor(10, TimeUnit.SECONDS), "Standalone verification did not finish");
			return process.exitValue();
		} finally {
			if (process.isAlive()) process.destroyForcibly();
		}
	}

	private static String plugin(String artifact) {
		return "/project/build/plugins/plugin[artifactId='" + artifact + "']";
	}

	private static String execution(String artifact, String id) {
		return plugin(artifact) + "/executions/execution[id='" + id + "']";
	}

	private static Path root() {
		Path path = Path.of(System.getProperty("user.dir")).toAbsolutePath();
		while (path != null && !Files.exists(path.resolve("sandbox_target/eclipse.target"))) path = path.getParent();
		if (path == null) throw new AssertionError("Cannot locate the Sandbox repository");
		return path;
	}

	private static Document xml(String file) throws Exception {
		var factory = DocumentBuilderFactory.newInstance();
		factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
		factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
		factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
		try (var input = Files.newInputStream(root().resolve(file))) {
			return factory.newDocumentBuilder().parse(input);
		}
	}

	private static String value(Document pom, String expression) throws Exception {
		return XPathFactory.newInstance().newXPath().evaluate(expression, pom).strip();
	}

	private static Set<String> values(Document pom, String expression) throws Exception {
		Set<String> result = new LinkedHashSet<>();
		for (Node node : XPathFactory.newInstance().newXPath().compile(expression).evaluateExpression(pom, XPathNodes.class)) {
			result.add(node.getTextContent().strip());
		}
		return result;
	}
}
