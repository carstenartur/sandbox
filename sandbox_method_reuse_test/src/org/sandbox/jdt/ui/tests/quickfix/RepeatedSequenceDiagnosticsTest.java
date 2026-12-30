/*******************************************************************************
 * Copyright (c) 2026 Carsten Hammer.
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0, available at
 * https://www.eclipse.org/legal/epl-2.0/
 * SPDX-License-Identifier: EPL-2.0
 *******************************************************************************/
package org.sandbox.jdt.ui.tests.quickfix;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import javax.tools.ToolProvider;

import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.jdt.core.IJavaElement;
import org.eclipse.jdt.core.IJavaProject;
import org.eclipse.jdt.core.IPackageFragmentRoot;
import org.eclipse.jdt.core.IType;
import org.eclipse.jdt.core.JavaCore;
import org.eclipse.jdt.core.WorkingCopyOwner;
import org.eclipse.jdt.core.dom.AST;
import org.eclipse.jdt.core.dom.ASTParser;
import org.eclipse.jdt.core.dom.CompilationUnit;
import org.eclipse.jdt.core.search.IJavaSearchConstants;
import org.eclipse.jdt.core.search.SearchEngine;
import org.eclipse.jdt.core.search.SearchMatch;
import org.eclipse.jdt.core.search.SearchParticipant;
import org.eclipse.jdt.core.search.SearchPattern;
import org.eclipse.jdt.core.search.SearchRequestor;
import org.eclipse.jdt.core.search.TypeNameRequestor;
import org.eclipse.jdt.internal.corext.refactoring.nls.NLSElement;
import org.eclipse.jdt.internal.corext.refactoring.nls.NLSScanner;
import org.eclipse.jdt.internal.ui.JavaPlugin;
import org.eclipse.jdt.launching.IVMInstall;
import org.eclipse.jdt.launching.JavaRuntime;
import org.eclipse.jdt.ui.cleanup.CleanUpContext;
import org.eclipse.jdt.ui.cleanup.CleanUpOptions;
import org.eclipse.jface.text.Document;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.sandbox.jdt.internal.corext.fix.helper.RepeatedCodeSequenceExtractor;
import org.sandbox.jdt.internal.corext.fix2.MYCleanUpConstants;
import org.sandbox.jdt.internal.ui.fix.MethodReuseCleanUpCore;
import org.sandbox.jdt.ui.tests.quickfix.rules.CompilerDiagnosticAssertions;

/** Compilation contracts reduced from complete pinned SWT and JDT source units. */
@SuppressWarnings("nls")
class RepeatedSequenceDiagnosticsTest {

	private static final AtomicInteger PROJECT_SEQUENCE= new AtomicInteger();

	private IProject resource;
	private IJavaProject project;
	private boolean autoBuilding;
	private IVMInstall originalVm;
	private IVMInstall createdVm;

	@BeforeEach
	void createProject() throws Exception {
		JavaPlugin.getDefault().getPreferenceStore();
		var workspace= ResourcesPlugin.getWorkspace();
		var workspaceDescription= workspace.getDescription();
		autoBuilding= workspaceDescription.isAutoBuilding();
		workspaceDescription.setAutoBuilding(false);
		workspace.setDescription(workspaceDescription);
		originalVm= JavaRuntime.getDefaultVMInstall();
		if (originalVm == null) {
			var type= JavaRuntime.getVMInstallTypes()[0];
			createdVm= type.createVMInstall("repeated-sequence-diagnostics");
			createdVm.setName("Repeated sequence diagnostics");
			createdVm.setInstallLocation(Path.of(System.getProperty("java.home")).toFile());
			JavaRuntime.setDefaultVMInstall(createdVm, null);
		}
		resource= workspace.getRoot().getProject("RepeatedSequenceDiagnostics" + PROJECT_SEQUENCE.incrementAndGet());
		resource.create(null);
		resource.open(null);
		var description= resource.getDescription();
		description.setNatureIds(new String[] { JavaCore.NATURE_ID });
		resource.setDescription(description, null);
		resource.getFolder("src").create(true, true, null);
		project= JavaCore.create(resource);
		project.setRawClasspath(new org.eclipse.jdt.core.IClasspathEntry[] {
				JavaCore.newSourceEntry(resource.getFullPath().append("src")),
				JavaCore.newContainerEntry(JavaRuntime.newDefaultJREContainerPath()) },
				resource.getFullPath().append("bin"), null);
		var options= project.getOptions(false);
		JavaCore.setComplianceOptions(JavaCore.VERSION_21, options);
		options.put(JavaCore.COMPILER_RELEASE, JavaCore.ENABLED);
		project.setOptions(options);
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

	static Stream<Arguments> sources() {
		return Stream.of(
				Arguments.of("yield-with-two-live-outputs", """
						package test1;
						public class Sample {
							public static float run(int choice, float a, float b, float c) {
								float x, y;
								float z = switch (choice) {
									case 0 -> { x = a; y = b; yield c; }
									case 1 -> { x = b; y = c; yield a; }
									default -> { x = c; y = a; yield b; }
								};
								return x + y + z;
							}
						}
						""", false),
				Arguments.of("new-assignment-to-parameter", """
						package test1;
						public class Sample {
							public static int first(String[] values) {
								int total = 0;
								for (int i = 0; i < values.length; i++) {
									String text = values[i].trim();
									System.out.println(text);
									total += text.length();
								}
								return total;
							}
							public static int second(String[] values) {
								int total = 1;
								for (int i = 0; i < values.length; i++) {
									String text = values[i].trim();
									System.out.println(text);
									total += text.length();
								}
								return total * 2;
							}
						}
						""", false),
				Arguments.of("constructor-parameters-become-shadowing-method-parameters", """
						package test1;
						public class Sample {
							private String name;
							private int height;
							private int style;
							public Sample(String name, int height, int style) {
								setName(name);
								setHeight(height);
								setStyle(style);
							}
							public Sample(String name, int height, int style, boolean trace) {
								setName(name);
								setHeight(height);
								setStyle(style);
								if (trace) System.out.println(this.name);
							}
							private void setName(String value) { this.name = value; }
							private void setHeight(int value) { this.height = value; }
							private void setStyle(int value) { this.style = value; }
							public int size() { return this.height + this.style; }
						}
						""", false),
				Arguments.of("safe-sequence-still-extracted", """
						package test1;
						public class Sample {
							public void first(String value) {
								String text = value.trim();
								text = text.toLowerCase();
								System.out.println(text);
							}
							public void second(String input) {
								String text = input.trim();
								text = text.toLowerCase();
								System.out.println(text);
							}
						}
						""", true));
	}

	@ParameterizedTest(name= "{0}")
	@MethodSource("sources")
	void preservesCompleteUnitDiagnostics(String name, String source, boolean mustExtract) throws Exception {
		Map<String, String> preferences= Map.copyOf(project.getOptions(false));
		var unit= project.getPackageFragmentRoot(resource.getFolder("src")).createPackageFragment("test1", false, null)
				.createCompilationUnit("Sample.java", source, false, null);
		var parser= ASTParser.newParser(AST.getJLSLatest());
		parser.setSource(unit);
		parser.setResolveBindings(true);
		var root= (CompilationUnit) parser.createAST(null);
		assertFalse(Arrays.stream(root.getProblems()).anyMatch(problem -> problem.isError()),
				Arrays.toString(root.getProblems()));
		var diagnostics= CompilerDiagnosticAssertions.capture(unit);
		var fix= RepeatedCodeSequenceExtractor.createFix(unit, root, 3);
		if (mustExtract) {
			assertNotNull(fix, "Safe repeated sequences must remain supported");
		}
		if (fix != null) {
			var change= fix.createChange(null);
			var undo= change.perform(null);
			try {
				diagnostics.assertNoNewDiagnostics();
				assertTrue(unit.getSource().contains("extractedSequence"));
			} finally {
				assertNotNull(undo);
				var redo= undo.perform(null);
				if (redo != null) redo.dispose();
				undo.dispose();
				change.dispose();
			}
		}
		assertEquals(source, unit.getSource());
		assertEquals(preferences, project.getOptions(false));
		diagnostics.assertRestored();
	}

	@ParameterizedTest(name= "binary {0} subtype, extraction={1}")
	@CsvSource({ "member,false", "local,false", "anonymous,false", "topLevel,true" })
	void handlesBinarySubtypesWithoutSource(String kind, boolean mustExtract, @TempDir Path directory) throws Exception {
		String source= """
				package test1;
				public class Sample {
					public void first(String value) {
						String text = value.trim();
						text = text.toLowerCase();
						System.out.println(text);
					}
					public void second(String input) {
						String text = input.trim();
						text = text.toLowerCase();
						System.out.println(text);
					}
				}
				""";
		var unit= project.getPackageFragmentRoot(resource.getFolder("src")).createPackageFragment("test1", false, null)
				.createCompilationUnit("Sample.java", source, false, null);
		var binaryRoot= addBinarySubtype(directory, source, kind);
		assertTrue(binaryRoot.exists() && binaryRoot.isArchive(), "The fixture must be a resolved classpath archive");
		// Wait for the index of this test's own archive before the project-wide search.
		var indexedOwners= new ArrayList<String>();
		new SearchEngine().searchAllTypeNames("test1".toCharArray(), SearchPattern.R_EXACT_MATCH | SearchPattern.R_CASE_SENSITIVE,
				"BinaryOwner".toCharArray(), SearchPattern.R_EXACT_MATCH | SearchPattern.R_CASE_SENSITIVE,
				IJavaSearchConstants.TYPE, SearchEngine.createJavaSearchScope(new IJavaElement[] { binaryRoot }),
				new TypeNameRequestor() {
					@Override
					public void acceptType(int modifiers, char[] packageName, char[] simpleTypeName,
							char[][] enclosingTypeNames, String path) {
						indexedOwners.add(path);
					}
				}, IJavaSearchConstants.WAIT_UNTIL_READY_TO_SEARCH, null);
		assertEquals(1, indexedOwners.size(),
				() -> "Expected one indexed BinaryOwner in " + binaryRoot.getPath() + ", found " + indexedOwners);
		var found= new ArrayList<IType>();
		new SearchEngine().search(SearchPattern.createPattern("test1.Sample", IJavaSearchConstants.TYPE,
				IJavaSearchConstants.IMPLEMENTORS, SearchPattern.R_CASE_SENSITIVE),
				new SearchParticipant[] { SearchEngine.getDefaultSearchParticipant() },
				SearchEngine.createJavaSearchScope(new IJavaElement[] { project }), new SearchRequestor() {
					@Override public void acceptSearchMatch(SearchMatch match) {
						if (match.getAccuracy() == SearchMatch.A_ACCURATE && match.getElement() instanceof IType type)
							found.add(type);
					}
				}, null);
		assertFalse(found.isEmpty(), "The real project search must see the binary subtype");
		for (IType type : found) {
			assertTrue(type.isBinary());
			assertNull(type.getCompilationUnit());
			assertNull(type.getClassFile().getSource(), "The binary fixture has no source attachment");
			assertEquals(!mustExtract, type.isLocal() || type.isAnonymous() || type.isMember());
		}
		var parser= ASTParser.newParser(AST.getJLSLatest());
		parser.setSource(unit);
		parser.setResolveBindings(true);
		var root= (CompilationUnit) parser.createAST(null);
		var diagnostics= CompilerDiagnosticAssertions.capture(unit);
		assertEquals(0, diagnostics.baselineErrors());
		var fix= RepeatedCodeSequenceExtractor.createFix(unit, root, 3);
		if (mustExtract) {
			assertNotNull(fix, "A top-level binary subtype does not require a source AST in Extract Method");
			var change= fix.createChange(null);
			var undo= change.perform(null);
			try { diagnostics.assertNoNewDiagnostics(); assertTrue(unit.getSource().contains("extractedSequence")); }
			finally {
				assertNotNull(undo);
				var redo= undo.perform(null);
				if (redo != null) redo.dispose();
				undo.dispose();
				change.dispose();
			}
		} else assertNull(fix, "An uninspectable nested binary subtype must keep its source base unchanged");
		assertEquals(source, unit.getSource());
		diagnostics.assertRestored();
	}

	private IPackageFragmentRoot addBinarySubtype(Path directory, String baseSource, String kind) throws Exception {
		Path base= Files.writeString(directory.resolve("Sample.java"), baseSource, StandardCharsets.UTF_8);
		String declaration= switch (kind) {
			case "member" -> "public class BinaryOwner { public static class Child extends Sample {} }";
			case "local" -> "public class BinaryOwner { public Object child() { class Child extends Sample {} return new Child(); } }";
			case "anonymous" -> "public class BinaryOwner { public Object child() { return new Sample() {}; } }";
			case "topLevel" -> "public class BinaryOwner extends Sample {}";
			default -> throw new IllegalArgumentException(kind);
		};
		Path subclass= Files.writeString(directory.resolve("BinaryOwner.java"), ("package test1; " + declaration),
				StandardCharsets.UTF_8);
		Path classes= Files.createDirectory(directory.resolve("classes"));
		var output= new ByteArrayOutputStream();
		var compiler= ToolProvider.getSystemJavaCompiler();
		assertNotNull(compiler, "The Java 25 test runtime must provide the fixture compiler");
		assertEquals(0, compiler.run(null, output, output, "--release", "21", "-proc:none", "-d", classes.toString(),
				base.toString(), subclass.toString()), output.toString(StandardCharsets.UTF_8));
		var archive= new ByteArrayOutputStream();
		try (var jar= new JarOutputStream(archive); var files= Files.walk(classes)) {
			for (Path binary : files.filter(Files::isRegularFile).toList()) {
				if (binary.endsWith("Sample.class")) continue;
				jar.putNextEntry(new JarEntry(classes.relativize(binary).toString().replace(java.io.File.separatorChar, '/')));
				Files.copy(binary, jar);
				jar.closeEntry();
			}
		}
		// Register the complete JAR as a workspace resource before changing the
		// classpath. This avoids a race with external archive discovery in JDT.
		var library= resource.getFile("binary-subtype.jar");
		try (var input= new ByteArrayInputStream(archive.toByteArray())) {
			library.create(input, false, null);
		}
		var entries= project.getRawClasspath();
		var extended= Arrays.copyOf(entries, entries.length + 1);
		extended[entries.length]= JavaCore.newLibraryEntry(library.getFullPath(), null, null);
		project.setRawClasspath(extended, null);
		return project.getPackageFragmentRoot(library);
	}

	@Test
	void removesNlsMarkersForLiteralsEliminatedByDelegation() throws Exception {
		String source= """
				package test1;
				public final class Sample {
					public String first() { return ""; } //$NON-NLS-1$
					public String second() { return ""; } //$NON-NLS-1$
				}
				""";
		String result= performCleanup(source, MYCleanUpConstants.METHOD_REUSE_INLINE_SEQUENCES, true);
		assertTrue(result.contains("return first();"), result);
	}

	@Test
	void retainsNlsMarkersWhenDelegationMovesLiteralArguments() throws Exception {
		String source= """
				package test1;
				public final class Sample {
					private static void append(StringBuilder buffer, String key, String first, String second) {
						append(buffer, key, new String[] { first, second });
					}
					private static void append(StringBuilder buffer, String key, String[] names) {
						for (String name : names) buffer.append(key).append(name);
					}
					public static void update(StringBuilder buffer, String first, String second) {
						append(buffer,
							"key", //$NON-NLS-1$ Stable preference key.
							new String[] { first, second });
					}
				}
				""";
		String result= performCleanup(source, MYCleanUpConstants.METHOD_REUSE_INLINE_SEQUENCES, true);
		assertFalse(result.substring(result.indexOf("public static void update")).contains("new String[]"), result);
		assertTrue(result.contains("Stable preference key."), result);
	}

	@Test
	void relocatesNlsMarkersFromTwoStatementsAndRetainsExplanations() throws Exception {
		String source= """
				package test1;
				public final class Sample {
					private static void append(StringBuilder buffer, String first, String second) {
						buffer.append(first);
						buffer.append(second);
					}
					public static void update(StringBuilder buffer) {
						buffer.append("left"); //$NON-NLS-1$ First component.
						buffer.append("right"); //$NON-NLS-1$ Second component.
					}
				}
				""";
		String result= performCleanup(source, MYCleanUpConstants.METHOD_REUSE_INLINE_SEQUENCES, true);
		assertTrue(result.substring(result.indexOf("public static void update")).contains("append(buffer,"), result);
		assertTrue(result.contains("First component."), result);
		assertTrue(result.contains("Second component."), result);
	}

	@ParameterizedTest
	@ValueSource(booleans= { true, false })
	void keepsNlsIntentForMovedAndUnchangedLiteralsOnTheSameLine(boolean tagFirst) throws Exception {
		String source= """
				package test1;
				public final class Sample {
					private static void append(StringBuilder buffer, String first, String second) {
						buffer.append(first);
						buffer.append(second);
					}
					public static void update(StringBuilder buffer) {
						buffer.append("left"); buffer.append("right"); buffer.append("tail".length()); LEFT_TAG //$NON-NLS-2$ //$NON-NLS-3$ Keep length.
					}
				}
				""".replace("LEFT_TAG", tagFirst ? "//$NON-NLS-1$" : "");
		String result= performCleanup(source, MYCleanUpConstants.METHOD_REUSE_INLINE_SEQUENCES, true);
		Set<String> tagged= Arrays.stream(NLSScanner.scan(result)).flatMap(line -> Arrays.stream(line.getElements()))
				.filter(NLSElement::hasTag).map(NLSElement::getValue).collect(Collectors.toSet());
		assertEquals(tagFirst ? Set.of("\"left\"", "\"right\"", "\"tail\"") : Set.of("\"right\"", "\"tail\""), tagged);
		assertTrue(result.contains("Keep length."), result);
	}

	@Test
	void retainsTheDirectSuperCallRequiredByAnOverride() throws Exception {
		String source= """
				package test1;
				class Parent { public void changed() {} }
				public final class Sample extends Parent {
					private void notifyChange() { super.changed(); }
					@Override public void changed() { super.changed(); }
					public void update() { notifyChange(); }
				}
				""";
		String result= performCleanup(source, MYCleanUpConstants.METHOD_REUSE_INLINE_SEQUENCES, false);
		assertTrue(result.substring(result.indexOf("@Override")).contains("super.changed();"), result);
	}

	@Test
	void doesNotCreditOldResourceWarningsAgainstAnExtractedMethod() throws Exception {
		String source= """
				package test1;
				public final class Sample {
					private static class Logger extends Thread {
						final StringBuilder buffer = new StringBuilder();
						Logger(java.io.InputStream input) { buffer.append(input); }
					}
					public static String first(Process process) throws InterruptedException {
						try {
							Logger error = new Logger(process.getErrorStream());
							Logger output = new Logger(process.getInputStream());
							error.start();
							output.start();
							process.waitFor();
							error.join();
							output.join();
							String result = error.buffer.toString();
							if (result.isEmpty()) result = output.buffer.toString();
							return result.trim();
						} finally { process.destroy(); }
					}
					public static String second(Process process) throws InterruptedException {
						try {
							Logger error = new Logger(process.getErrorStream());
							Logger output = new Logger(process.getInputStream());
							error.start();
							output.start();
							process.waitFor();
							error.join();
							output.join();
							String result = error.buffer.toString();
							if (result.isEmpty()) result = output.buffer.toString();
							return result.toLowerCase();
						} finally { process.destroy(); }
					}
				}
				""";
		performCleanup(source, MYCleanUpConstants.METHOD_REUSE_CLEANUP, false);
	}

	@ParameterizedTest
	@CsvSource({ "LinkedHashMap,class Sample,false", "Map,class Sample,true", "LinkedHashMap,record Sample(),true" })
	void extractedParametersPreserveCollectionAbstractions(String type, String owner, boolean extract) throws Exception {
		String source= """
				package test1;
				import java.util.LinkedHashMap;
				import java.util.Map;
				public OWNER {
					public static void first(String key) {
						TYPE<String, String> values = new LinkedHashMap<>();
						values.put(key, "first");
						System.out.println(values.get(key));
						consume(values);
						values.clear();
					}
					public static void second(String key) {
						TYPE<String, String> values = new LinkedHashMap<>();
						values.put(key, "second");
						System.out.println(values.get(key));
						consume(values);
						values.clear();
					}
					private static void consume(Map<String, String> values) { System.out.println("map"); }
					private static void consume(LinkedHashMap<String, String> values) { System.out.println("ordered"); }
				}
				""".replace("TYPE", type).replace("OWNER", owner);
		String transformed= performCleanup(source, MYCleanUpConstants.METHOD_REUSE_CLEANUP, extract);
		if (extract) assertTrue(transformed.contains("extractedSequence("), transformed);
		else assertEquals(source, transformed);
	}

	@ParameterizedTest
	@CsvSource({ "ArrayList,false", "List,true" })
	void extractedResultsPreserveCollectionAbstractions(String type, boolean extract) throws Exception {
		String source= """
				package test1;
				import java.util.ArrayList;
				import java.util.List;
				public class Sample {
					public static int first(String input) {
						TYPE<String> values = new ArrayList<>();
						values.add(input);
						values.add(input.trim());
						return consume(values);
					}
					public static int second(String input) {
						TYPE<String> values = new ArrayList<>();
						values.add(input);
						values.add(input.trim());
						return values.size() + 1;
					}
					private static int consume(ArrayList<String> values) { return values.size() * 2; }
					private static int consume(List<String> values) { return values.size(); }
				}
				""".replace("TYPE", type);
		String transformed= performCleanup(source, MYCleanUpConstants.METHOD_REUSE_CLEANUP, extract);
		if (extract) assertTrue(transformed.contains("extractedSequence("), transformed);
		else assertEquals(source, transformed);
	}

	@Test
	void skipsHigherRankedConcreteResultAndExtractsIndependentSequence() throws Exception {
		String source= """
				package test1;
				import java.util.ArrayList;
				public class Sample {
					public static int first(String input) {
						ArrayList<String> values = new ArrayList<>();
						values.add(input);
						values.add(input.trim());
						values.add(input.toLowerCase());
						return values.size();
					}
					public static boolean second(String input) {
						ArrayList<String> values = new ArrayList<>();
						values.add(input);
						values.add(input.trim());
						values.add(input.toLowerCase());
						return values.contains(input);
					}
					public static void logFirst(String value) {
						String text = value.trim();
						text = text.toLowerCase();
						System.out.println(text);
					}
					public static void logSecond(String value) {
						String text = value.trim();
						text = text.toLowerCase();
						System.out.println(text);
					}
				}
				""";
		String transformed= performCleanup(source, MYCleanUpConstants.METHOD_REUSE_CLEANUP, true);
		assertTrue(transformed.contains("void extractedSequence(String value)"), transformed);
		assertFalse(transformed.contains("ArrayList<String> extractedSequence"), transformed);
	}

	private String performCleanup(String source, String option, boolean requireChange) throws Exception {
		var unit= project.getPackageFragmentRoot(resource.getFolder("src"))
				.createPackageFragment("test1", false, null).createCompilationUnit("Sample.java", source, false, null);
		var parser= ASTParser.newParser(AST.getJLSLatest());
		parser.setSource(unit);
		parser.setResolveBindings(true);
		var root= (CompilationUnit) parser.createAST(null);
		assertFalse(Arrays.stream(root.getProblems()).anyMatch(problem -> problem.isError()),
				Arrays.toString(root.getProblems()));
		Map<String, String> preferences= Map.copyOf(project.getOptions(false));
		var diagnostics= CompilerDiagnosticAssertions.capture(unit);
		var cleanup= new MethodReuseCleanUpCore(Map.of(option, CleanUpOptions.TRUE));
		var fix= cleanup.createFix(new CleanUpContext(unit, root));
		if (requireChange) assertNotNull(fix, "Safe delegation must remain available");
		if (fix == null) return source;
		var change= fix.createChange(null);
		var undo= change.perform(null);
		try {
			diagnostics.assertNoNewDiagnostics();
			return unit.getSource();
		} finally {
			assertNotNull(undo);
			var redo= undo.perform(null);
			if (redo != null) redo.dispose();
			undo.dispose();
			change.dispose();
			assertEquals(source, unit.getSource());
			assertEquals(preferences, project.getOptions(false));
			diagnostics.assertRestored();
		}
	}

	@Test
	void previewsTheCurrentPrivateWorkingCopyWithoutReadingTheOlderFile() throws Exception {
		String saved= "package test1; public class Sample {}\n";
		String source= """
				package test1;
				public class Sample {
					public void first(String value) {
						String text = value.trim();
						text = text.toLowerCase();
						System.out.println(text);
					}
					public void second(String input) {
						String text = input.trim();
						text = text.toLowerCase();
						System.out.println(text);
					}
				}
				""";
		var primary= project.getPackageFragmentRoot(resource.getFolder("src"))
				.createPackageFragment("test1", false, null).createCompilationUnit("Sample.java", saved, false, null);
		var unit= primary.getWorkingCopy(new WorkingCopyOwner() { }, null);
		try {
			unit.getBuffer().setContents(source);
			var parser= ASTParser.newParser(AST.getJLSLatest());
			parser.setSource(unit);
			parser.setResolveBindings(true);
			var root= (CompilationUnit) parser.createAST(null);
			var diagnostics= CompilerDiagnosticAssertions.capture(unit);
			var fix= RepeatedCodeSequenceExtractor.createFix(unit, root, 3);
			assertNotNull(fix, "The valid extraction uses the private working-copy source");
			var change= fix.createChange(null);
			try {
				Document preview= new Document(source);
				change.getEdit().copy().apply(preview);
				assertTrue(preview.get().contains("extractedSequence"));
				assertEquals(source, unit.getSource(), "Creating a preview must not mutate the working copy");
				unit.getBuffer().setContents(preview.get());
				diagnostics.assertNoNewDiagnostics();
				unit.getBuffer().setContents(source);
				diagnostics.assertRestored();
				assertEquals(saved, primary.getSource(), "The underlying file is outside this preview");
			} finally {
				change.dispose();
			}
		} finally {
			unit.discardWorkingCopy();
		}
	}
}
