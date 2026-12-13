/*******************************************************************************
 * Copyright (c) 2026 Carsten Hammer.
 *
 * This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License 2.0
 * which accompanies this distribution, and is available at
 * https://www.eclipse.org/legal/epl-2.0/
 *
 * SPDX-License-Identifier: EPL-2.0
 *******************************************************************************/
package org.sandbox.jdt.ui.helper.views;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.xpath.XPathConstants;
import javax.xml.xpath.XPathFactory;

import org.junit.jupiter.api.Test;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/** Protects the ownership boundary between Usage View and Help SWTBot tests. */
public class EclipseHelpTestModuleBoundaryTest {

	private static final Set<String> HELP_TEST_SOURCES= Set.of(
			"AtomicPreviewScreenshotGeometryTest.java", //$NON-NLS-1$
			"BundleClassFingerprint.java", //$NON-NLS-1$
			"BundleClassFingerprintTest.java", //$NON-NLS-1$
			"CleanupScenarioRunner.java", //$NON-NLS-1$
			"CleanupScenarioRunnerTest.java", //$NON-NLS-1$
			"CleanupScreenshotScenario.java", //$NON-NLS-1$
			"CleanupScreenshotScenarioTest.java", //$NON-NLS-1$
			"CleanupScreenshotScenarios.java", //$NON-NLS-1$
			"CleanupSourceSnapshot.java", //$NON-NLS-1$
			"CleanupSourceSnapshotTest.java", //$NON-NLS-1$
			"CleanupWizardDriver.java", //$NON-NLS-1$
			"CleanupWorkbenchDriver.java", //$NON-NLS-1$
			"CodePatternsConfigurationScreenshot.java", //$NON-NLS-1$
			"CodePatternsScreenshotVisibility.java", //$NON-NLS-1$
			"CodePatternsScreenshotVisibilityTest.java", //$NON-NLS-1$
			"CoordinatedJUnitPreviewSWTBotScenario.java", //$NON-NLS-1$
			"EclipseHelpScreenshotEvidenceTest.java", //$NON-NLS-1$
			"EclipseHelpStructureTest.java", //$NON-NLS-1$
			"EclipseHelpTestModuleBoundaryTest.java", //$NON-NLS-1$
			"FocusedCleanupConfigurationScreenshots.java", //$NON-NLS-1$
			"JFaceCaptureState.java", //$NON-NLS-1$
			"JUnitBestEffortCleanupDialogSWTBotTest.java", //$NON-NLS-1$
			"JUnitCleanupTabSelectionContract.java", //$NON-NLS-1$
			"MathematicsHelpScreenshots.java", //$NON-NLS-1$
			"MathematicsHelpScreenshotsSWTBotTest.java", //$NON-NLS-1$
			"PdeXmlQuickFixScreenshot.java", //$NON-NLS-1$
			"PinnedEncodingInventory.java", //$NON-NLS-1$
			"PinnedEncodingPreviewSWTBotTest.java", //$NON-NLS-1$
			"PinnedFilePreviewDriver.java", //$NON-NLS-1$
			"PinnedFilePreviewCaptureSWTBotTest.java", //$NON-NLS-1$
			"PinnedFilePreviewPositionTest.java", //$NON-NLS-1$
			"PinnedCoordinatedJUnitPreviewSWTBotTest.java", //$NON-NLS-1$
			"PinnedJUnitPreviewSWTBotTest.java", //$NON-NLS-1$
			"PinnedStatusPreviewSWTBotTest.java", //$NON-NLS-1$
			"PreviewContract.java", //$NON-NLS-1$
			"SandboxAtomicPreviewPatchedJdtSWTBotTest.java", //$NON-NLS-1$
			"SandboxCheckout.java", //$NON-NLS-1$
			"SandboxHelpScreenshotsMergeGateSWTBotTest.java", //$NON-NLS-1$
			"SandboxHelpScreenshotsSWTBotTest.java"); //$NON-NLS-1$

	private static final Set<String> USAGE_VIEW_TEST_SOURCES= Set.of(
			"ContainerAnalysisPerformanceIT.java", //$NON-NLS-1$
			"ContainerAnalysisServiceTest.java", //$NON-NLS-1$
			"ContainerAnalysisViewSWTBotTest.java", //$NON-NLS-1$
			"ContainerCleanupOverlapTest.java", //$NON-NLS-1$
			"JavaHelperViewSWTBotTest.java", //$NON-NLS-1$
			"JavaHelperViewTest.java"); //$NON-NLS-1$

	@Test
	public void usageViewTestPluginContainsOnlyUsageViewTests() throws Exception {
		Path repository= SandboxCheckout.locate(null);
		Path sources= repository.resolve(
				"sandbox_usage_view_test/src/org/sandbox/jdt/ui/helper/views"); //$NON-NLS-1$
		assertEquals(USAGE_VIEW_TEST_SOURCES, javaSources(sources),
				"Help and cleanup scenarios must not drift back into the Usage View test fragment"); //$NON-NLS-1$
	}

	@Test
	public void helpSwtBotPluginOwnsEverySharedHelpScenario() throws Exception {
		Path repository= SandboxCheckout.locate(null);
		Path sources= repository.resolve(
				"sandbox_eclipse_help_swtbot_test/src/org/sandbox/jdt/ui/helper/views"); //$NON-NLS-1$
		assertEquals(HELP_TEST_SOURCES, javaSources(sources));

		String manifest= read(repository,
				"sandbox_eclipse_help_swtbot_test/META-INF/MANIFEST.MF"); //$NON-NLS-1$
		assertTrue(manifest.contains(
				"Bundle-SymbolicName: sandbox_eclipse_help_swtbot_test;singleton:=true")); //$NON-NLS-1$
		assertFalse(manifest.contains("Fragment-Host:"), //$NON-NLS-1$
				"The Help SWTBot module must remain independent of every product bundle"); //$NON-NLS-1$
		assertFalse(read(repository, "sandbox_eclipse_help_swtbot_test/pom.xml") //$NON-NLS-1$
				.contains("sandbox_usage_view"), //$NON-NLS-1$
				"The Help SWTBot module must not use Usage View as a test host"); //$NON-NLS-1$
	}

	@Test
	public void reactorsAndWorkflowsUseTheDedicatedModule() throws Exception {
		Path repository= SandboxCheckout.locate(null);
		assertTrue(read(repository, "pom.xml") //$NON-NLS-1$
				.contains("<module>sandbox_eclipse_help_swtbot_test</module>")); //$NON-NLS-1$

		Node helpBuild= readPom(repository.resolve("sandbox_help_build/pom.xml")); //$NON-NLS-1$
		Set<String> modules= texts(helpBuild, "/project/modules/module"); //$NON-NLS-1$
		for (String required : Set.of("../sandbox_eclipse_help_swtbot_test", "../sandbox_junit_cleanup_feature", //$NON-NLS-1$ //$NON-NLS-2$
				"../sandbox-junit-migration-support", "../sandbox_junit_cleanup_jdt5")) { //$NON-NLS-1$ //$NON-NLS-2$
			assertTrue(modules.contains(required), required);
		}
		Set<String> allModules= texts(helpBuild, "/project/modules/module | /project/profiles/profile/modules/module"); //$NON-NLS-1$
		for (String forbidden : Set.of("../sandbox_usage_view_test", "../sandbox_usage_view")) { //$NON-NLS-1$ //$NON-NLS-2$
			assertFalse(allModules.contains(forbidden), forbidden);
		}

		assertWorkflowUsesDedicatedModule(repository,
				".github/workflows/eclipse-help-screenshots.yml"); //$NON-NLS-1$
		assertWorkflowUsesDedicatedModule(repository,
				".github/workflows/patched-jdt-ui-atomic-help-screenshot.yml"); //$NON-NLS-1$
	}

	@Test
	public void generalSwtbotDoesNotStartSpecializedScreenshotPipelines() throws Exception {
		Node configuration= configuration(profile("swtbot")); //$NON-NLS-1$
		assertEquals(Set.of(
				"**/PinnedEncodingPreviewSWTBotTest.class", //$NON-NLS-1$
				"**/PinnedCoordinatedJUnitPreviewSWTBotTest.class", //$NON-NLS-1$
				"**/PinnedJUnitPreviewSWTBotTest.class", //$NON-NLS-1$
				"**/PinnedStatusPreviewSWTBotTest.class", //$NON-NLS-1$
				"**/SandboxHelpScreenshotsSWTBotTest.class", //$NON-NLS-1$
				"**/SandboxHelpScreenshotsMergeGateSWTBotTest.class", //$NON-NLS-1$
				"**/MathematicsHelpScreenshotsSWTBotTest.class", //$NON-NLS-1$
				"**/SandboxAtomicPreviewPatchedJdtSWTBotTest.class"), //$NON-NLS-1$
				texts(configuration, "excludes/exclude")); //$NON-NLS-1$
		assertEquals(Set.of("**/*Test.class"), texts(configuration, "includes/include")); //$NON-NLS-1$ //$NON-NLS-2$
		assertEquals(Set.of("true"), texts(configuration, "failIfNoTests")); //$NON-NLS-1$ //$NON-NLS-2$
	}

	@Test
	public void generalSwtbotInstallsTheJUnitCleanupWhoseDialogItExercises() throws Exception {
		Node swtbot= profile("swtbot"); //$NON-NLS-1$
		assertEquals(Set.of("${project.version}"), texts(swtbot, //$NON-NLS-1$
				"dependencies/dependency[groupId='org.sandbox' and artifactId='sandbox_junit_cleanup']/version")); //$NON-NLS-1$
		assertEquals(Set.of("eclipse-plugin"), texts(configuration(swtbot), //$NON-NLS-1$
				"dependencies/dependency[artifactId='sandbox_junit_cleanup']/type")); //$NON-NLS-1$
	}

	@Test
	public void specializedScreenshotsRemainExplicitlyRunnableWithTheirOwnDependencies() throws Exception {
		Node screenshots= profile("help-screenshots"); //$NON-NLS-1$
		Node configuration= configuration(screenshots);
		assertTrue(texts(configuration, "excludes/exclude").isEmpty()); //$NON-NLS-1$
		assertEquals(Set.of("override"), texts(configuration, "excludes/@combine.self")); //$NON-NLS-1$ //$NON-NLS-2$
		assertEquals(Set.of("${help.screenshot.testClass}"), texts(configuration, "testClass")); //$NON-NLS-1$ //$NON-NLS-2$
		assertEquals(Set.of("true"), texts(configuration, "failIfNoTests")); //$NON-NLS-1$ //$NON-NLS-2$
		assertTrue(texts(configuration, "dependencies/dependency/artifactId") //$NON-NLS-1$
				.containsAll(Set.of("sandbox_junit_cleanup", "sandbox_jface_cleanup", "sandbox_int_to_enum"))); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
		Path repository= SandboxCheckout.locate(null);
		assertTrue(read(repository, ".github/workflows/eclipse-help-screenshots.yml") //$NON-NLS-1$
				.contains("-Dhelp.screenshot.testClass=org.sandbox.jdt.ui.helper.views.SandboxHelpScreenshotsMergeGateSWTBotTest")); //$NON-NLS-1$
		assertTrue(read(repository, ".github/workflows/patched-jdt-ui-atomic-help-screenshot.yml") //$NON-NLS-1$
				.contains("-Dhelp.screenshot.testClass=org.sandbox.jdt.ui.helper.views.SandboxAtomicPreviewPatchedJdtSWTBotTest")); //$NON-NLS-1$
	}

	private static Node readPom(Path path) throws Exception {
		var factory= DocumentBuilderFactory.newDefaultInstance();
		factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
		factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true); //$NON-NLS-1$
		factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, ""); //$NON-NLS-1$
		factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, ""); //$NON-NLS-1$
		return factory.newDocumentBuilder().parse(path.toFile());
	}

	private static Node profile(String id) throws Exception {
		Node document= readPom(SandboxCheckout.locate(null).resolve("sandbox_eclipse_help_swtbot_test/pom.xml")); //$NON-NLS-1$
		Node profile= (Node) XPathFactory.newDefaultInstance().newXPath().evaluate(
				"/project/profiles/profile[id='" + id + "']", document, XPathConstants.NODE); //$NON-NLS-1$ //$NON-NLS-2$
		assertNotNull(profile, id);
		return profile;
	}

	private static Node configuration(Node profile) throws Exception {
		Node configuration= (Node) XPathFactory.newDefaultInstance().newXPath().evaluate(
				"build/plugins/plugin[artifactId='tycho-surefire-plugin']/configuration", //$NON-NLS-1$
				profile, XPathConstants.NODE);
		assertNotNull(configuration);
		return configuration;
	}

	private static Set<String> texts(Node context, String expression) throws Exception {
		NodeList nodes= (NodeList) XPathFactory.newDefaultInstance().newXPath()
				.evaluate(expression, context, XPathConstants.NODESET);
		Set<String> values= new HashSet<>();
		for (int index= 0; index < nodes.getLength(); index++) {
			values.add(nodes.item(index).getTextContent().strip());
		}
		return Set.copyOf(values);
	}

	private static void assertWorkflowUsesDedicatedModule(Path repository, String relativePath)
			throws IOException {
		String workflow= read(repository, relativePath);
		assertTrue(workflow.contains(
				"sandbox_eclipse_help_swtbot_test/target/surefire-reports"), //$NON-NLS-1$
				relativePath);
		assertFalse(workflow.contains("sandbox_usage_view_test/target"), relativePath); //$NON-NLS-1$
	}

	private static Set<String> javaSources(Path directory) throws IOException {
		try (Stream<Path> paths= Files.list(directory)) {
			return paths.filter(Files::isRegularFile)
					.map(EclipseHelpTestModuleBoundaryTest::fileName)
					.filter(name -> name.endsWith(".java")) //$NON-NLS-1$
					.collect(Collectors.toUnmodifiableSet());
		}
	}

	private static String fileName(Path path) {
		Path fileName= path.getFileName();
		if (fileName == null) {
			throw new IllegalArgumentException("Directory entry has no file name: " + path); //$NON-NLS-1$
		}
		return fileName.toString();
	}

	private static String read(Path repository, String relativePath) throws IOException {
		return Files.readString(repository.resolve(relativePath), StandardCharsets.UTF_8);
	}
}
