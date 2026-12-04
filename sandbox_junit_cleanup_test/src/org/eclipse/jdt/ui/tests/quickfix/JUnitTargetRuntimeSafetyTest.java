/*******************************************************************************
 * Copyright (c) 2026 Carsten Hammer and others.
 * This program and the accompanying materials are made available under the
 * Eclipse Public License 2.0: https://www.eclipse.org/legal/epl-2.0/
 * SPDX-License-Identifier: EPL-2.0
 *******************************************************************************/
package org.eclipse.jdt.ui.tests.quickfix;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.jdt.core.IClasspathEntry;
import org.eclipse.jdt.core.ICompilationUnit;
import org.eclipse.jdt.core.IJavaProject;
import org.eclipse.jdt.core.JavaCore;
import org.eclipse.jdt.core.compiler.IProblem;
import org.eclipse.jdt.core.dom.AST;
import org.eclipse.jdt.core.dom.ASTParser;
import org.eclipse.jdt.core.dom.CompilationUnit;
import org.eclipse.jdt.internal.corext.fix.CompilationUnitRewriteOperationsFixCore;
import org.eclipse.jdt.internal.corext.fix.CompilationUnitRewriteOperationsFixCore.CompilationUnitRewriteOperation;
import org.eclipse.jdt.internal.ui.JavaPlugin;
import org.eclipse.jdt.junit.JUnitCore;
import org.eclipse.jdt.launching.IVMInstall;
import org.eclipse.jdt.launching.JavaRuntime;
import org.eclipse.jdt.ui.cleanup.CleanUpContext;
import org.eclipse.jdt.ui.cleanup.CleanUpOptions;
import org.eclipse.ltk.core.refactoring.Change;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.sandbox.jdt.internal.corext.fix2.MYCleanUpConstants;
import org.sandbox.jdt.internal.ui.fix.JUnitCleanUp;
import org.sandbox.jdt.internal.ui.fix.JUnitCleanUpCore;
import org.sandbox.jdt.triggerpattern.cleanup.HintFileFixCore;
import org.sandbox.jdt.ui.tests.quickfix.rules.CompilerDiagnosticAssertions;

/** Real project classpaths must authorize both Java and bundled-hint migrations. */
@SuppressWarnings("nls")
class JUnitTargetRuntimeSafetyTest {

	private IProject resource;
	private IJavaProject project;
	private boolean autoBuilding;
	private IVMInstall originalVm;
	private IVMInstall createdVm;

	@BeforeEach
	void createJUnit4Project() throws Exception {
		JavaPlugin.getDefault().getPreferenceStore();
		var workspace= ResourcesPlugin.getWorkspace();
		var description= workspace.getDescription();
		autoBuilding= description.isAutoBuilding();
		description.setAutoBuilding(false);
		workspace.setDescription(description);
		originalVm= JavaRuntime.getDefaultVMInstall();
		if (originalVm == null) {
			createdVm= JavaRuntime.getVMInstallTypes()[0].createVMInstall("junit-target-runtime");
			createdVm.setName("JUnit target runtime regression");
			createdVm.setInstallLocation(Path.of(System.getProperty("java.home")).toFile());
			JavaRuntime.setDefaultVMInstall(createdVm, null);
		}
		resource= workspace.getRoot().getProject("JUnitTargetRuntimeSafety");
		resource.create(null);
		resource.open(null);
		var projectDescription= resource.getDescription();
		projectDescription.setNatureIds(new String[] { JavaCore.NATURE_ID });
		resource.setDescription(projectDescription, null);
		var source= resource.getFolder("src");
		source.create(true, true, null);
		project= JavaCore.create(resource);
		project.setRawClasspath(new IClasspathEntry[] { JavaCore.newSourceEntry(source.getFullPath()),
				JavaCore.newContainerEntry(JavaRuntime.newDefaultJREContainerPath()),
				JavaCore.newContainerEntry(JUnitCore.JUNIT4_CONTAINER_PATH) }, resource.getFullPath().append("bin"), null);
		var options= project.getOptions(false);
		JavaCore.setComplianceOptions(JavaCore.VERSION_17, options);
		options.put(JavaCore.COMPILER_PB_MAX_PER_UNIT, "0");
		project.setOptions(options);
		assertNotNull(project.findType("org.junit.Test"));
		assertNull(project.findType("org.junit.jupiter.api.Test"));
	}

	@AfterEach
	void deleteProject() throws Exception {
		try {
			if (resource != null && resource.exists()) resource.delete(true, true, null);
		} finally {
			if (createdVm != null) {
				JavaRuntime.setDefaultVMInstall(originalVm, null);
				createdVm.getVMInstallType().disposeVMInstall(createdVm.getId());
			}
			var workspace= ResourcesPlugin.getWorkspace();
			var description= workspace.getDescription();
			description.setAutoBuilding(autoBuilding);
			workspace.setDescription(description);
		}
	}

	@ParameterizedTest
	@ValueSource(strings= { "strict", "best-effort", "compatibility" })
	void retainsJUnit3And4WithoutJupiter(String mode) throws Exception {
		ICompilationUnit junit3= unit("Legacy", "public class Legacy extends junit.framework.TestCase { public void testValue() { assertTrue(true); } }");
		ICompilationUnit junit4= unit("Modern", "public class Modern { @org.junit.Test public void value() { org.junit.Assert.assertTrue(true); } }");
		var options= migrationOptions();
		options.put("cleanup.junitcleanup_best_effort", Boolean.toString("best-effort".equals(mode)));
		options.put("cleanup.junitcleanup_6_compatibility", Boolean.toString("compatibility".equals(mode)));
		applyCleanup(new ICompilationUnit[] { junit3, junit4 }, options, false, "");
	}

	@Test
	void migratesCoordinatedHierarchyWithJupiter() throws Exception {
		addJupiter();
		ICompilationUnit base= unit("Base", "public abstract class Base extends junit.framework.TestCase { public void testInherited() { assertTrue(true); } }");
		ICompilationUnit leaf= unit("Leaf", "public class Leaf extends Base { public void testLocal() { assertEquals(1, 1); } }");
		applyCleanup(new ICompilationUnit[] { base, leaf }, migrationOptions(), true, "org.junit.jupiter.api.Test");
	}

	@ParameterizedTest
	@ValueSource(booleans= { false, true })
	void coordinatedScopeAndPreviewRequireTheActualTargetRuntime(boolean jupiterAvailable) throws Exception {
		if (jupiterAvailable) addJupiter();
		ICompilationUnit fixture= unit("SharedResource",
				"public class SharedResource extends org.junit.rules.ExternalResource {"
				+ " @Override protected void before() throws Throwable {} @Override protected void after() {} }");
		ICompilationUnit consumer= unit("RuleUser",
				"public class RuleUser { @org.junit.Rule public SharedResource resource = new SharedResource(); }");
		var options= Map.of(MYCleanUpConstants.JUNIT_CLEANUP, CleanUpOptions.TRUE,
				MYCleanUpConstants.JUNIT_CLEANUP_4_RULEEXTERNALRESOURCE, CleanUpOptions.TRUE);
		var cleanup= new JUnitCleanUp(options);
		var units= new ICompilationUnit[] { fixture, consumer };
		var diagnostics= CompilerDiagnosticAssertions.capture(units);
		var classpath= List.of(project.getRawClasspath());
		try {
			var scope= cleanup.expandCleanUpScope(project, List.of(fixture), null);
			assertEquals(jupiterAvailable ? Set.of(fixture, consumer) : Set.of(), Set.copyOf(scope));
			assertFalse(cleanup.checkPreConditions(project, units, null).hasFatalError());
			assertEquals(jupiterAvailable ? 1 : 0, cleanup.getCoordinatedCleanUpPreview(project).size());
			if (!jupiterAvailable) {
				for (ICompilationUnit unit : units) assertNull(cleanup.createFix(new CleanUpContext(unit, parse(unit))));
			}
			assertEquals(classpath, List.of(project.getRawClasspath()));
			diagnostics.assertRestored();
		} finally {
			cleanup.checkPostConditions(null);
		}
	}

	@Test
	void rechecksJupiterAfterPlanning() throws Exception {
		addJupiter();
		ICompilationUnit unit= unit("Legacy", "public class Legacy extends junit.framework.TestCase { public void testValue() { assertTrue(true); } }");
		var cleanup= new JUnitCleanUpCore(migrationOptions());
		try {
			assertFalse(cleanup.checkPreConditions(project, new ICompilationUnit[] { unit }, null).hasFatalError());
			project.setRawClasspath(Arrays.stream(project.getRawClasspath())
					.filter(entry -> !JUnitCore.JUNIT5_CONTAINER_PATH.equals(entry.getPath()))
					.toArray(IClasspathEntry[]::new), null);
			assertNull(project.findType("org.junit.jupiter.api.Test"));
			var diagnostics= CompilerDiagnosticAssertions.capture(unit);
			assertNull(cleanup.createFix(new CleanUpContext(unit, parse(unit))));
			diagnostics.assertRestored();
		} finally {
			cleanup.checkPostConditions(null);
		}
	}

	@ParameterizedTest
	@ValueSource(booleans= { true, false })
	void lostTestsDoNotRequireOrIntroduceJupiter(boolean importedJUnit4Test) throws Exception {
		String prefix= importedJUnit4Test ? "import org.junit.Test; " : "";
		String annotation= importedJUnit4Test ? "@Test" : "@org.junit.Test";
		ICompilationUnit unit= unit("Example", prefix + "public class Example { " + annotation
				+ " public void known() {} public void testLost() {} }");
		var options= migrationOptions();
		options.put(MYCleanUpConstants.JUNIT_CLEANUP_4_LOST_TESTS, CleanUpOptions.TRUE);
		applyCleanup(new ICompilationUnit[] { unit }, options, importedJUnit4Test, "org.junit.Test");
	}

	static Stream<Arguments> hints() {
		return Stream.of(
				Arguments.of("junit5", "public class Example { public void check() { org.junit.Assert.assertTrue(true); } }", "org.junit.jupiter.api.Assertions"),
				Arguments.of("assume5", "public class Example { public void check() { org.junit.Assume.assumeTrue(true); } }", "org.junit.jupiter.api.Assumptions"),
				Arguments.of("annotations5", "public class Example { @org.junit.Test public void check() {} }", "org.junit.jupiter.api.Test"));
	}

	static Stream<Arguments> migratingHints() {
		// Annotation DSL execution has a separate, already disabled integration contract.
		return hints().filter(arguments -> !"annotations5".equals(arguments.get()[0]));
	}

	@ParameterizedTest
	@MethodSource("hints")
	void bundledHintsRetainSourcesWithoutTargetRuntime(String hint, String source, String target) throws Exception {
		assertNull(project.findType(target));
		applyHint(hint, source, false, target);
	}

	@ParameterizedTest
	@MethodSource("migratingHints")
	void bundledHintsMigrateWithTargetRuntime(String hint, String source, String target) throws Exception {
		addJupiter();
		assertNotNull(project.findType(target));
		applyHint(hint, source, true, target);
	}

	private void addJupiter() throws Exception {
		var classpath= new ArrayList<>(List.of(project.getRawClasspath()));
		classpath.add(JavaCore.newContainerEntry(JUnitCore.JUNIT5_CONTAINER_PATH));
		project.setRawClasspath(classpath.toArray(IClasspathEntry[]::new), null);
		assertNotNull(project.findType("org.junit.jupiter.api.Test"));
	}

	private ICompilationUnit unit(String name, String body) throws Exception {
		return project.getPackageFragmentRoot(resource.getFolder("src"))
				.createPackageFragment("test", true, null)
				.createCompilationUnit(name + ".java", "package test; " + body, false, null);
	}

	private static Map<String, String> migrationOptions() {
		return new HashMap<>(Map.of(MYCleanUpConstants.JUNIT_CLEANUP, CleanUpOptions.TRUE,
				MYCleanUpConstants.JUNIT3_CLEANUP, CleanUpOptions.TRUE,
				MYCleanUpConstants.JUNIT_CLEANUP_3_TEST, CleanUpOptions.TRUE,
				MYCleanUpConstants.JUNIT_CLEANUP_4_TEST, CleanUpOptions.TRUE,
				MYCleanUpConstants.JUNIT_CLEANUP_4_ASSERT, CleanUpOptions.TRUE));
	}

	private void applyCleanup(ICompilationUnit[] units, Map<String, String> options,
			boolean expectedChange, String target) throws Exception {
		var cleanup= new JUnitCleanUpCore(options);
		var changes= new ArrayList<Change>();
		try {
			assertFalse(cleanup.checkPreConditions(project, units, null).hasFatalError());
			for (ICompilationUnit unit : units) {
				var fix= cleanup.createFix(new CleanUpContext(unit, parse(unit)));
				if (fix != null) changes.add(fix.createChange(null));
			}
			applyAndUndo(units, changes, expectedChange, target);
		} finally {
			cleanup.checkPostConditions(null);
		}
	}

	private void applyHint(String hint, String source, boolean expectedChange, String target) throws Exception {
		ICompilationUnit unit= unit("Example", source);
		CompilationUnit root= parse(unit);
		var operations= new LinkedHashSet<CompilationUnitRewriteOperation>();
		// Use the production extension/resource path, with no manual guard registration.
		HintFileFixCore.findOperations(root, operations, Set.of(hint));
		var changes= new ArrayList<Change>();
		if (!operations.isEmpty()) {
			changes.add(new CompilationUnitRewriteOperationsFixCore("JUnit hint", root,
					operations.toArray(CompilationUnitRewriteOperation[]::new)).createChange(null));
		}
		applyAndUndo(new ICompilationUnit[] { unit }, changes, expectedChange, target);
	}

	private void applyAndUndo(ICompilationUnit[] units, List<Change> changes,
			boolean expectedChange, String target) throws Exception {
		var originals= new ArrayList<String>();
		for (ICompilationUnit unit : units) {
			originals.add(unit.getSource());
			assertTrue(Arrays.stream(parse(unit).getProblems()).noneMatch(IProblem::isError));
		}
		var classpath= List.of(project.getRawClasspath());
		var diagnostics= CompilerDiagnosticAssertions.capture(units);
		var undo= new ArrayList<Change>();
		try {
			for (Change change : changes) {
				change.initializeValidationData(null);
				Change reverse= change.perform(null);
				assertNotNull(reverse);
				undo.add(reverse);
			}
			diagnostics.assertNoNewDiagnostics();
			assertEquals(expectedChange, !changes.isEmpty());
			if (expectedChange) {
				for (ICompilationUnit unit : units) assertTrue(unit.getSource().contains(target), unit.getSource());
			}
			assertEquals(classpath, List.of(project.getRawClasspath()));
		} finally {
			for (Change reverse : undo.reversed()) {
				var redo= reverse.perform(null);
				if (redo != null) redo.dispose();
				reverse.dispose();
			}
			changes.forEach(Change::dispose);
			for (int i= 0; i < units.length; i++) assertEquals(originals.get(i), units[i].getSource());
			diagnostics.assertRestored();
		}
	}

	private static CompilationUnit parse(ICompilationUnit unit) {
		ASTParser parser= ASTParser.newParser(AST.getJLSLatest());
		parser.setSource(unit);
		parser.setResolveBindings(true);
		return (CompilationUnit) parser.createAST(null);
	}
}
