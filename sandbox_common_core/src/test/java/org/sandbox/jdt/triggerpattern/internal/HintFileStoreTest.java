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
 *     Carsten Hammer - initial API and implementation
 *******************************************************************************/
package org.sandbox.jdt.triggerpattern.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.sandbox.jdt.triggerpattern.api.HintFile;
import org.sandbox.jdt.triggerpattern.llm.CommitEvaluation;

/**
 * Tests for {@link HintFileStore} — inferred rule registration,
 * persistence, and promotion.
 */
class HintFileStoreTest {

	private HintFileStore store;

	@BeforeEach
	void setUp() {
		store = new HintFileStore();
	}

	@Test
	@Timeout(15)
	void concurrentBundleLoadWaitsForTheFirstPass() throws Exception {
		var enteredLoader = new CountDownLatch(1);
		var releaseLoader = new CountDownLatch(1);
		ClassLoader blockedLoader = resources(name -> {
			enteredLoader.countDown();
			try {
				assertTrue(releaseLoader.await(10, TimeUnit.SECONDS));
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				throw new AssertionError(e);
			}
			return "";
		});
		try (var executor = Executors.newSingleThreadExecutor()) {
			var first = executor.submit(() -> store.loadBundledLibraries(blockedLoader));
			var second = new FutureTask<>(() -> store.loadBundledLibraries(blockedLoader));
			try {
				assertTrue(enteredLoader.await(10, TimeUnit.SECONDS));
				Thread caller = Thread.ofPlatform().start(second);
				// Release the first caller only when the second has reached the store or returned.
				while (!second.isDone()) {
					var state = caller.getState();
					if (state == Thread.State.BLOCKED || state == Thread.State.WAITING || state == Thread.State.TIMED_WAITING) {
						break;
					}
					Thread.sleep(1);
				}
			} finally {
				releaseLoader.countDown();
			}
			var completed = Set.copyOf(first.get());
			assertEquals(HintFileStore.getBundledLibraryNames().length, completed.size());
			assertEquals(completed, Set.copyOf(second.get()));
		}
	}

	@Test
	void retriesMissingAndMalformedBundlesWithoutReplacingRegisteredHints() throws Exception {
		store.loadFromString("manual", "<!id: manual>");
		var loaded = store.loadBundledLibraries(resources(name -> switch (name) {
			case "collections.sandbox-hint", "performance.sandbox-hint" -> null;
			case "modernize-java9.sandbox-hint" -> "not a valid dsl rule";
			default -> "";
		}));
		assertEquals(HintFileStore.getBundledLibraryNames().length - 3, loaded.size());
		assertFalse(loaded.contains("manual"));

		store.loadFromString("performance", "<!id: manual-override>");
		var manualOverride = store.getHintFile("performance");
		var previous = store.getHintFile("modernize-java11");
		var requested = new ArrayList<String>();
		var retried = store.loadBundledLibraries(resources(name -> {
			requested.add(name);
			return "";
		}));
		assertEquals(List.of("collections.sandbox-hint", "modernize-java9.sandbox-hint"), requested);
		assertTrue(retried.containsAll(List.of("manual", "performance", "collections", "modernize-java9")));
		assertSame(manualOverride, store.getHintFile("performance"));
		assertSame(previous, store.getHintFile("modernize-java11"));

		store.unregister("collections");
		assertFalse(store.loadBundledLibraries(resources(name -> {
			throw new AssertionError(name);
		})).contains("collections"));
		store.clear();
		assertEquals(HintFileStore.getBundledLibraryNames().length,
				store.loadBundledLibraries(resources(name -> "")).size());
		assertNull(store.getHintFile("manual"));
	}

	@Test
	void bundleWithAnIoFailureIsRetriedBeforeRegistration() {
		var failing = new ClassLoader(null) {
			@Override
			public InputStream getResourceAsStream(String path) {
				if (path.endsWith("/collections.sandbox-hint")) {
					return new ByteArrayInputStream(new byte[0]) {
						@Override
						public void close() throws IOException {
							throw new IOException("incomplete resource");
						}
					};
				}
				return InputStream.nullInputStream();
			}
		};
		assertFalse(store.loadBundledLibraries(failing).contains("collections"));
		assertNull(store.getHintFile("collections"));
		assertTrue(store.loadBundledLibraries(resources(name -> {
			assertEquals("collections.sandbox-hint", name);
			return "";
		})).contains("collections"));
	}

	private static ClassLoader resources(Function<String, String> source) {
		return new ClassLoader(null) {
			@Override
			public InputStream getResourceAsStream(String path) {
				String content = source.apply(path.substring(path.lastIndexOf('/') + 1));
				return content == null ? null : new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8));
			}
		};
	}

	// ---- registerInferredRules (single HintFile) ----

	@Test
	void testRegisterInferredRulesSingle() {
		HintFile hf = new HintFile();
		store.registerInferredRules(hf, "abc123");

		assertEquals(1, store.getInferredHintFiles().size());
		assertNotNull(store.getHintFile("inferred:abc123"));
	}

	// ---- registerInferredRules (batch CommitEvaluation) ----

	@Test
	void testRegisterInferredRulesBatchWithValidEvaluations() {
		CommitEvaluation eval = createEvaluation("commit1",
				"<!id: test>\nnew Boolean(true)\n=> Boolean.TRUE\n;;\n");
		CommitEvaluation eval2 = createEvaluation("commit2",
				"<!id: test2>\nold()\n=> newer()\n;;\n");

		List<String> ids = store.registerInferredRules(List.of(eval, eval2), "test-repo");

		assertEquals(2, ids.size());
		assertTrue(ids.get(0).startsWith("inferred:"));
		assertTrue(ids.get(1).startsWith("inferred:"));
		assertEquals(2, store.getInferredHintFiles().size());
	}

	@Test
	void testRegisterInferredRulesBatchSkipsIrrelevant() {
		CommitEvaluation irrelevant = new CommitEvaluation(
				"commit1", "msg", "repo", Instant.now(), null,
				false, "not relevant", false, null,
				0, 0, 0, CommitEvaluation.TrafficLight.NOT_APPLICABLE,
				null, false, null, false, null, null, null, null, null, null, null, null, null);

		List<String> ids = store.registerInferredRules(List.of(irrelevant), "src");

		assertTrue(ids.isEmpty());
	}

	@Test
	void testRegisterInferredRulesBatchSkipsNullDslRule() {
		CommitEvaluation noRule = createEvaluation("commit1", null);

		List<String> ids = store.registerInferredRules(List.of(noRule), "src");

		assertTrue(ids.isEmpty());
	}

	@Test
	void testRegisterInferredRulesBatchSkipsBlankDslRule() {
		CommitEvaluation blankRule = createEvaluation("commit1", "   ");

		List<String> ids = store.registerInferredRules(List.of(blankRule), "src");

		assertTrue(ids.isEmpty());
	}

	@Test
	void testRegisterInferredRulesBatchSkipsInvalidDsl() {
		CommitEvaluation badDsl = createEvaluation("commit1", "not a valid dsl rule");

		List<String> ids = store.registerInferredRules(List.of(badDsl), "src");

		assertTrue(ids.isEmpty());
	}

	@Test
	void testRegisterInferredRulesBatchNullList() {
		List<String> ids = store.registerInferredRules((List<CommitEvaluation>) null, "src");

		assertTrue(ids.isEmpty());
	}

	// ---- getInferredHintFiles ----

	@Test
	void testGetInferredHintFilesExcludesManual() throws HintFileParser.HintParseException {
		store.loadFromString("manual:rule1",
				"<!id: manual:rule1>\nnew Boolean(true)\n=> Boolean.TRUE\n;;\n");

		HintFile inferred = new HintFile();
		store.registerInferredRules(inferred, "abc");

		List<HintFile> result = store.getInferredHintFiles();
		assertEquals(1, result.size());
		assertTrue(result.get(0).getId().startsWith("inferred:"));
	}

	// ---- promoteToManual ----

	@Test
	void testPromoteToManual() {
		HintFile hf = new HintFile();
		store.registerInferredRules(hf, "abc123");

		store.promoteToManual("inferred:abc123");

		assertNull(store.getHintFile("inferred:abc123"));
		assertNotNull(store.getHintFile("manual:abc123"));
		assertTrue(store.getInferredHintFiles().isEmpty());
	}

	@Test
	void testPromoteNonExistentIsNoOp() {
		store.promoteToManual("inferred:doesnotexist");
		// Should not throw
	}

	// ---- persistence ----

	@Test
	void testSaveAndLoadInferredHintFiles(@TempDir Path tempDir) throws IOException {
		CommitEvaluation eval = createEvaluation("commit1",
				"<!id: persisted>\nnew Boolean(true)\n=> Boolean.TRUE\n;;\n");
		List<String> originalIds = store.registerInferredRules(List.of(eval), "test-repo");

		List<Path> written = store.saveInferredHintFiles(tempDir);

		assertFalse(written.isEmpty());
		for (Path p : written) {
			assertTrue(Files.exists(p));
			String content = Files.readString(p, StandardCharsets.UTF_8);
			assertFalse(content.isBlank());
		}

		// Load into a fresh store and verify ID mapping
		HintFileStore store2 = new HintFileStore();
		List<String> loaded = store2.loadInferredHintFiles(tempDir);

		assertFalse(loaded.isEmpty());
		assertFalse(store2.getInferredHintFiles().isEmpty());
		// Verify that the loaded IDs match the original registered IDs
		for (String originalId : originalIds) {
			assertNotNull(store2.getHintFile(originalId),
					"Reloaded store should contain hint file with original ID: " + originalId);
		}
	}

	@Test
	void testSaveCreatesHintsDirectory(@TempDir Path tempDir) throws IOException {
		HintFile hf = new HintFile();
		hf.addRule(new org.sandbox.jdt.triggerpattern.api.TransformationRule(null, null,
				new org.sandbox.jdt.triggerpattern.api.Pattern("old()", org.sandbox.jdt.triggerpattern.api.PatternKind.METHOD_CALL, null, null, null, null, null),
				null,
				List.of(org.sandbox.jdt.triggerpattern.api.RewriteAlternative.otherwise("newer()")), null, null));
		store.registerInferredRules(hf, "xyz");

		List<Path> written = store.saveInferredHintFiles(tempDir);

		assertFalse(written.isEmpty());
		assertTrue(Files.isDirectory(tempDir.resolve(".hints")));
	}

	@Test
	void overwritesExistingHintInProject(@TempDir Path project) throws IOException {
		assertOverwrite(project);
	}

	private void assertOverwrite(Path project) throws IOException {
		HintFile hint = new HintFile();
		store.registerInferredRules(hint, "fixture");
		Path first = store.saveInferredHintFiles(project).getFirst();
		hint.setTags(List.of("updated"));
		assertEquals(List.of(first), store.saveInferredHintFiles(project));
		assertEquals(new HintFileSerializer().serialize(hint), Files.readString(first, StandardCharsets.UTF_8));
	}

	@Test
	void overwritesExistingHintOnZipFileSystem(@TempDir Path directory) throws IOException {
		try (var zip = FileSystems.newFileSystem(directory.resolve("project.zip"), Map.of("create", "true"))) {
			assertOverwrite(zip.getPath("/"));
		}
	}

	@Test
	@EnabledOnOs({ OS.LINUX, OS.MAC })
	void rejectsLinkedHintDirectory(@TempDir Path project) throws IOException {
		store.registerInferredRules(new HintFile(), "fixture");
		Path other = Files.createDirectory(project.resolve("other"));
		Files.createSymbolicLink(project.resolve(".hints"), other);
		assertThrows(IOException.class, () -> store.saveInferredHintFiles(project));
		try (var entries = Files.list(other)) {
			assertEquals(0L, entries.count());
		}
	}

	@Test
	@EnabledOnOs({ OS.LINUX, OS.MAC })
	void rejectsLinkedHintDestination(@TempDir Path project) throws IOException {
		store.registerInferredRules(new HintFile(), "fixture");
		Path hints = Files.createDirectory(project.resolve(".hints"));
		Path other = Files.writeString(project.resolve("other"), "fixture", StandardCharsets.UTF_8);
		Files.createSymbolicLink(hints.resolve("ai-inferred-fixture.sandbox-hint"), other);
		assertThrows(IOException.class, () -> store.saveInferredHintFiles(project));
		assertEquals("fixture", Files.readString(other, StandardCharsets.UTF_8));
	}

	@Test
	void testLoadFromNonExistentDirectoryReturnsEmpty(@TempDir Path tempDir) {
		List<String> loaded = store.loadInferredHintFiles(tempDir.resolve("nonexistent"));
		assertTrue(loaded.isEmpty());
	}

	@Test
	void testSaveWithNoInferredFilesReturnsEmpty(@TempDir Path tempDir) throws IOException {
		List<Path> written = store.saveInferredHintFiles(tempDir);
		assertTrue(written.isEmpty());
	}

	// ---- helpers ----

	private static CommitEvaluation createEvaluation(String commitHash, String dslRule) {
		return new CommitEvaluation(
				commitHash, "Test commit", "https://example.com",
				Instant.now(), null, true, null, false, null,
				5, 5, 3, CommitEvaluation.TrafficLight.GREEN,
				"TestCategory", false, null,
				dslRule != null, dslRule, null,
				null, null, "Test summary", "VALID", null, null, null);
	}
}
