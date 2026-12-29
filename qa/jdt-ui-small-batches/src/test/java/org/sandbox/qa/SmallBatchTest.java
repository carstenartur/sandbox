// SPDX-License-Identifier: EPL-2.0
package org.sandbox.qa;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.platform.engine.discovery.DiscoverySelectors.selectClass;

import java.io.File;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

import javax.tools.DiagnosticCollector;
import javax.tools.JavaFileObject;
import javax.tools.ToolProvider;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.platform.engine.TestExecutionResult;
import org.junit.platform.engine.support.descriptor.MethodSource;
import org.junit.platform.launcher.TestExecutionListener;
import org.junit.platform.launcher.TestIdentifier;
import org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder;
import org.junit.platform.launcher.core.LauncherFactory;
import org.junit.platform.launcher.listeners.SummaryGeneratingListener;

/** A classpath replay of eclipse-jdt/eclipse.jdt.ui at d28b6598b8effd1fe0f7119191b5c26112dc1da2. */
class SmallBatchTest {
	private static final String MANIPULATION = "org.eclipse.jdt.core.manipulation/";
	private static final String UI = "org.eclipse.jdt.ui.tests/ui/";
	private static final String REFACTORING = "org.eclipse.jdt.ui.tests.refactoring/test cases/";
	private static final String TESTS = "org/eclipse/jdt/ui/tests/";
	private static final Map<String, Integer> COUNTS = Map.of(
			"org.eclipse.jdt.ui.tests.hover.JavaCodeTokenizerTest", 97,
			"org.eclipse.jdt.ui.tests.core.HierarchicalASTVisitorTest", 1,
			"org.eclipse.jdt.ui.tests.refactoring.RenamingNameSuggestorTests", 8);

	@TempDir Path temp;

	@Test
	void comparePinnedClasses() throws Exception {
		Path root = Path.of(System.getProperty("source.root"));
		List<Path> product = List.of(
				pin(root, MANIPULATION + "common/org/eclipse/jdt/core/manipulation/internal/javadoc/JavaCodeTokenizer.java",
						"e6111227a361e3c4be8e5d0565e03195aadbc71613515b8c0f2ec31b28593e4d"),
				pin(root, MANIPULATION + "core extension/org/eclipse/jdt/internal/corext/dom/HierarchicalASTVisitor.java",
						"c93faa73b2755183bfe040584fb5e53c4d58fb037627710aa1488f116d07595c"),
				pin(root, MANIPULATION + "core extension/org/eclipse/jdt/internal/corext/refactoring/rename/RenamingNameSuggestor.java",
						"2c40d134ac58bbd58b1fa78a65f678f127694ce6948bbae6315f15cc049687be"));
		List<Path> original = List.of(
				pin(root, UI + TESTS + "hover/JavaCodeTokenizerTest.java",
						"9e38bc4206255ea5e390cfa71783ff52e5074eeac8f02a0972f405061e50af85"),
				pin(root, UI + TESTS + "core/HierarchicalASTVisitorTest.java",
						"aea8a5ccb024fe7babf84b4df659a676e7755df158f6b476f4e43cd929970a6b"),
				pin(root, REFACTORING + TESTS + "refactoring/RenamingNameSuggestorTests.java",
						"b93d02e5346128e81cbe2e0238de1843ff28887eb83405461e5b21bc6c322e3f"));
		var plugins = plugins(Path.of(System.getProperty("cli.home"), "plugins"));
		var baseline = run("before", product, original, plugins);
		String candidate = System.getProperty("candidate.root");
		if (candidate != null) {
			var migrated = COUNTS.keySet().stream().sorted()
					.map(name -> Path.of(candidate, name.replace('.', '/') + ".java")).toList();
			// Replay each package against the untouched remainder, then their union.
			var first = List.of(migrated.get(0), migrated.get(1), original.get(2));
			var second = List.of(original.get(0), original.get(1), migrated.get(2));
			assertEquals(baseline, run("core-hover", product, first, plugins));
			assertEquals(baseline, run("rename", product, second, plugins));
			assertEquals(baseline, run("after", product, migrated, plugins));
		}
	}

	private static Path pin(Path root, String file, String hash) throws Exception {
		Path source = root.resolve(file);
		assertEquals(hash, HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
				.digest(Files.readAllBytes(source))), file);
		return source;
	}

	private static List<Path> plugins(Path directory) throws IOException {
		List<Path> jars = new ArrayList<>();
		for (String id : List.of("jdt.core", "jdt.core.manipulation", "jdt.core.compiler.batch", "core.runtime",
				"core.resources", "core.jobs", "core.contenttype", "core.filesystem", "core.expressions",
				"equinox.common", "equinox.registry", "equinox.preferences", "osgi", "text")) {
			try (var files = Files.newDirectoryStream(directory, "org.eclipse." + id + "_*.jar")) {
				files.forEach(jars::add);
			}
			assertEquals(1, jars.stream().filter(p -> p.getFileName().toString().startsWith("org.eclipse." + id + "_")).count(), id);
		}
		return jars;
	}

	private record Result(List<String> diagnostics, Map<String, String> tests) {}

	private Result run(String phase, List<Path> product, List<Path> tests, List<Path> plugins) throws Exception {
		Path classes = Files.createDirectory(temp.resolve(phase));
		List<Path> inputs = new ArrayList<>(product);
		inputs.addAll(tests);
		var compiler = ToolProvider.getSystemJavaCompiler();
		assertNotNull(compiler, "Use a JDK");
		var diagnostics = new DiagnosticCollector<JavaFileObject>();
		String cp = System.getProperty("surefire.test.class.path", System.getProperty("java.class.path"))
				+ File.pathSeparator + plugins.stream().map(Path::toString).collect(Collectors.joining(File.pathSeparator));
		try (var manager = compiler.getStandardFileManager(diagnostics, Locale.ROOT, UTF_8)) {
			var options = List.of("--release", "25", "-proc:none", "-Xlint:all", "-classpath", cp, "-d", classes.toString());
			assertTrue(compiler.getTask(null, manager, diagnostics, options, null,
					manager.getJavaFileObjectsFromPaths(inputs)).call(), () -> List.copyOf(diagnostics.getDiagnostics()).toString());
		}
		var messages = diagnostics.getDiagnostics().stream().map(d -> d.getKind() + " " + d.getCode() + " "
				+ (d.getSource() == null ? "" : Path.of(d.getSource().toUri()).getFileName()) + " "
				+ d.getMessage(Locale.ROOT)).sorted().toList();
		Files.write(Path.of("target", phase + "-diagnostics.txt"), messages, UTF_8);

		// Prefer freshly compiled classes over signed product jars. The parent supplies both JUnit engines.
		List<URL> urls = new ArrayList<>();
		urls.add(classes.toUri().toURL());
		for (Path plugin : plugins) {
			urls.add(plugin.toUri().toURL());
		}
		Thread thread = Thread.currentThread();
		ClassLoader parent = thread.getContextClassLoader();
		try (var loader = new URLClassLoader(urls.toArray(URL[]::new), parent)) {
			thread.setContextClassLoader(loader);
			var request = LauncherDiscoveryRequestBuilder.request();
			for (String name : COUNTS.keySet()) {
				request.selectors(selectClass(loader.loadClass(name)));
			}
			var summary = new SummaryGeneratingListener();
			var inventory = new Inventory();
			LauncherFactory.create().execute(request.build(), summary, inventory);
			var totals = summary.getSummary();
			assertEquals(0, totals.getTotalFailureCount(), () -> totals.getFailures().stream()
					.map(f -> f.getTestIdentifier().getUniqueId() + " " + f.getException()).toList().toString());
			assertEquals(0, totals.getTestsSkippedCount() + totals.getTestsAbortedCount());
			assertEquals(106, totals.getTestsFoundCount());
			assertEquals(106, totals.getTestsSucceededCount());
			assertEquals(106, inventory.tests.size());
			assertEquals(COUNTS, inventory.classes);
			for (String row : inventory.rows) {
				boolean rename = row.startsWith("org.eclipse.jdt.ui.tests.refactoring.");
				boolean jupiter = switch (phase) {
				case "core-hover" -> !rename;
				case "rename" -> rename;
				case "after" -> true;
				case "before" -> false;
				default -> throw new IllegalArgumentException(phase);
				};
				assertTrue(row.endsWith(jupiter ? "\tjunit-jupiter" : "\tjunit-vintage"), row);
			}
			Files.write(Path.of("target", phase + "-tests.tsv"), inventory.rows.stream().sorted().toList(), UTF_8);
			System.out.printf("%s: %s, %d diagnostics%n", phase, inventory.classes, messages.size());
			return new Result(messages, inventory.tests);
		} finally {
			thread.setContextClassLoader(parent);
		}
	}

	private static final class Inventory implements TestExecutionListener {
		private final Map<String, String> tests = new TreeMap<>();
		private final Map<String, Integer> classes = new TreeMap<>();
		private final List<String> rows = new ArrayList<>();

		@Override
		public synchronized void executionFinished(TestIdentifier id, TestExecutionResult result) {
			if (id.isTest() && id.getSource().orElse(null) instanceof MethodSource method) {
				String identity = method.getClassName() + "#" + method.getMethodName();
				tests.put(identity, result.getStatus().name());
				classes.merge(method.getClassName(), 1, Integer::sum);
				rows.add(identity + "\t" + result.getStatus() + "\t" + id.getUniqueIdObject().getEngineId().orElseThrow());
			}
		}
	}
}
