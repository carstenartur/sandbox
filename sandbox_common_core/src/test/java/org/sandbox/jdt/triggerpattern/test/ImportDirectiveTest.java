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
package org.sandbox.jdt.triggerpattern.test;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.sandbox.jdt.triggerpattern.api.ImportDirective;
import org.sandbox.jdt.triggerpattern.api.RewriteAlternative;

/**
 * Tests for {@link ImportDirective}, especially the FQN-based inference methods.
 */
public class ImportDirectiveTest {

	@Test
	public void literalAndCommentContentsDoNotInferImports() {
		String source= "consume(\"java.util.List\", \"org.junit.Assert.assertEquals()\"); "
				+ "/* java.util.Set */ // java.util.Map\n"
				+ "consume(\"\"\"\njava.util.Queue\n\"\"\");";
		assertTrue(ImportDirective.detectFromPattern(source).isEmpty());
		assertTrue(ImportDirective.inferFromFqnPatterns(source, List.of(source)).isEmpty());
		assertTrue(ImportDirective.detectRemovedTypes(source,
				List.of(RewriteAlternative.otherwise("consume();"))).isEmpty());
	}

	@Test
	public void codeNamesStillInferImportsAlongsideLiteralsAndComments() {
		ImportDirective directive= ImportDirective.inferFromFqnPatterns(
				"consume(\"org.junit.Assert.assertEquals()\");",
				List.of("consume(java.util.Collections.emptyList(), \"java.util.List\"); /* java.util.Set */"));
		assertEquals(List.of("java.util.Collections"), directive.getAddImports());
		assertTrue(directive.getRemoveImports().isEmpty());
		assertTrue(directive.getReplaceStaticImports().isEmpty());
	}

	@Test
	public void infersTypeAndMethodAfterManyPackageSegments() {
		String packagePrefix = "segment.".repeat(2048); //$NON-NLS-1$
		String type = packagePrefix + "Source"; //$NON-NLS-1$
		String source = "consume(" + packagePrefix + "field, " + type + ".call())"; //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
		assertEquals(List.of(type), ImportDirective.detectFromPattern(source).getAddImports());

		ImportDirective directive = ImportDirective.inferFromFqnPatterns(source, List.of("target.Result.call()")); //$NON-NLS-1$
		assertEquals(List.of(type), directive.getRemoveImports());
		assertEquals("target.Result", directive.getReplaceStaticImports().get(type)); //$NON-NLS-1$
	}

	@Test
	public void keepsQualifiedNameBoundariesWhenTypeAndMemberMatchesOverlap() {
		String source = "badCase.pkg.Type.member.next.Other.run(9no.X, _none.Y, éuni.Name)"; //$NON-NLS-1$
		assertEquals(Set.of("pkg.Type", "member.next.Other", "uni.Name"), //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
				Set.copyOf(ImportDirective.detectFromPattern(source).getAddImports()));

		ImportDirective directive = ImportDirective.inferFromFqnPatterns(source,
				List.of("repl.One.member(repl.Two.run())")); //$NON-NLS-1$
		assertEquals(Map.of("pkg.Type", "repl.One", "next.Other", "repl.Two"), directive.getReplaceStaticImports()); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
	}

	@Test
	public void explicitNullMergeLeavesEveryDirectiveUnchanged() {
		ImportDirective directive= new ImportDirective(List.of("added.Type"), List.of("removed.Type"), //$NON-NLS-1$ //$NON-NLS-2$
				List.of("added.Type.member"), List.of("removed.Type.member")); //$NON-NLS-1$ //$NON-NLS-2$
		directive.replaceStaticImport("old.Type", "new.Type"); //$NON-NLS-1$ //$NON-NLS-2$
		directive.merge(null);
		assertAll(
				() -> assertEquals(List.of("added.Type"), directive.getAddImports()), //$NON-NLS-1$
				() -> assertEquals(List.of("removed.Type"), directive.getRemoveImports()), //$NON-NLS-1$
				() -> assertEquals(List.of("added.Type.member"), directive.getAddStaticImports()), //$NON-NLS-1$
				() -> assertEquals(List.of("removed.Type.member"), directive.getRemoveStaticImports()), //$NON-NLS-1$
				() -> assertEquals(Map.of("old.Type", "new.Type"), directive.getReplaceStaticImports())); //$NON-NLS-1$ //$NON-NLS-2$
	}

	@Test
	public void explicitSelfMergeAppendsListsAndKeepsStaticReplacement() {
		ImportDirective directive= new ImportDirective(List.of("added.Type"), List.of("removed.Type"), //$NON-NLS-1$ //$NON-NLS-2$
				List.of("added.Type.member"), List.of("removed.Type.member")); //$NON-NLS-1$ //$NON-NLS-2$
		directive.replaceStaticImport("old.Type", "new.Type"); //$NON-NLS-1$ //$NON-NLS-2$
		directive.merge(directive);
		assertAll(
				() -> assertEquals(List.of("added.Type", "added.Type"), directive.getAddImports()), //$NON-NLS-1$ //$NON-NLS-2$
				() -> assertEquals(List.of("removed.Type", "removed.Type"), directive.getRemoveImports()), //$NON-NLS-1$ //$NON-NLS-2$
				() -> assertEquals(List.of("added.Type.member", "added.Type.member"), directive.getAddStaticImports()), //$NON-NLS-1$ //$NON-NLS-2$
				() -> assertEquals(List.of("removed.Type.member", "removed.Type.member"), directive.getRemoveStaticImports()), //$NON-NLS-1$ //$NON-NLS-2$
				() -> assertEquals(Map.of("old.Type", "new.Type"), directive.getReplaceStaticImports())); //$NON-NLS-1$ //$NON-NLS-2$
	}

	@Test
	public void inferredImportsAcceptNullAndDuplicateReplacementEntries() {
		String replacement= "chosen.Target.call($x)"; //$NON-NLS-1$
		ImportDirective directive= ImportDirective.inferFromFqnPatterns("old.Legacy.call($x)", //$NON-NLS-1$
				Arrays.asList(null, replacement, replacement));
		assertEquals(List.of("chosen.Target"), directive.getAddImports()); //$NON-NLS-1$
		assertEquals(List.of("old.Legacy"), directive.getRemoveImports()); //$NON-NLS-1$
		assertEquals(Map.of("old.Legacy", "chosen.Target"), directive.getReplaceStaticImports()); //$NON-NLS-1$ //$NON-NLS-2$
	}

	@Test
	public void testDetectFromPatternWithFqn() {
		ImportDirective directive = ImportDirective.detectFromPattern(
				"java.util.Objects.equals($x, $y)"); //$NON-NLS-1$
		assertFalse(directive.isEmpty());
		assertTrue(directive.getAddImports().contains("java.util.Objects")); //$NON-NLS-1$
	}

	@Test
	public void testDetectFromPatternWithoutFqn() {
		ImportDirective directive = ImportDirective.detectFromPattern(
				"Objects.equals($x, $y)"); //$NON-NLS-1$
		assertTrue(directive.isEmpty(), "Short name should not be detected as FQN"); //$NON-NLS-1$
	}

	@Test
	public void testDetectFromPatternWithMultipleFqns() {
		ImportDirective directive = ImportDirective.detectFromPattern(
				"java.util.Objects.equals($x, java.nio.charset.StandardCharsets.UTF_8)"); //$NON-NLS-1$
		assertEquals(2, directive.getAddImports().size());
		assertTrue(directive.getAddImports().contains("java.util.Objects")); //$NON-NLS-1$
		assertTrue(directive.getAddImports().contains("java.nio.charset.StandardCharsets")); //$NON-NLS-1$
	}

	@Test
	public void testDetectFromPatternNull() {
		ImportDirective directive = ImportDirective.detectFromPattern(null);
		assertTrue(directive.isEmpty());
	}

	@Test
	public void testDetectFromPatternEmpty() {
		ImportDirective directive = ImportDirective.detectFromPattern(""); //$NON-NLS-1$
		assertTrue(directive.isEmpty());
	}

	@Test
	public void testDetectRemovedTypesBasic() {
		List<RewriteAlternative> alternatives = List.of(
				RewriteAlternative.otherwise("java.nio.charset.StandardCharsets.UTF_8")); //$NON-NLS-1$
		ImportDirective directive = ImportDirective.detectRemovedTypes(
				"java.io.FileReader.create($path)", alternatives); //$NON-NLS-1$
		assertFalse(directive.isEmpty());
		assertTrue(directive.getRemoveImports().contains("java.io.FileReader"), //$NON-NLS-1$
				"FQN in source but not in replacement should be a removeImport candidate"); //$NON-NLS-1$
	}

	@Test
	public void testDetectRemovedTypesNoChange() {
		List<RewriteAlternative> alternatives = List.of(
				RewriteAlternative.otherwise("java.util.Objects.equals($x, $y)")); //$NON-NLS-1$
		ImportDirective directive = ImportDirective.detectRemovedTypes(
				"java.util.Objects.equals($x, $y)", alternatives); //$NON-NLS-1$
		assertTrue(directive.isEmpty(),
				"Same FQNs in source and replacement should produce no removeImport"); //$NON-NLS-1$
	}

	@Test
	public void testDetectRemovedTypesNoFqnInSource() {
		List<RewriteAlternative> alternatives = List.of(
				RewriteAlternative.otherwise("Assertions.assertEquals($a, $b)")); //$NON-NLS-1$
		ImportDirective directive = ImportDirective.detectRemovedTypes(
				"Assert.assertEquals($a, $b)", alternatives); //$NON-NLS-1$
		assertTrue(directive.isEmpty(),
				"Short names should not be detected"); //$NON-NLS-1$
	}

	@Test
	public void testDetectRemovedTypesNullSource() {
		List<RewriteAlternative> alternatives = List.of(
				RewriteAlternative.otherwise("$x")); //$NON-NLS-1$
		ImportDirective directive = ImportDirective.detectRemovedTypes(null, alternatives);
		assertTrue(directive.isEmpty());
	}

	@Test
	public void testDetectRemovedTypesNullAlternatives() {
		ImportDirective directive = ImportDirective.detectRemovedTypes("java.io.File", null); //$NON-NLS-1$
		assertTrue(directive.isEmpty());
	}

	@Test
	public void testDetectRemovedTypesEmptyAlternatives() {
		ImportDirective directive = ImportDirective.detectRemovedTypes(
				"java.io.File", List.of()); //$NON-NLS-1$
		assertTrue(directive.isEmpty());
	}
	
	// --- inferFromFqnPatterns tests ---
	
	@Test
	public void testInferFromFqnPatternsAddAndRemove() {
		ImportDirective directive = ImportDirective.inferFromFqnPatterns(
				"org.junit.Assert.assertEquals($expected, $actual)", //$NON-NLS-1$
				List.of("org.junit.jupiter.api.Assertions.assertEquals($expected, $actual)")); //$NON-NLS-1$
		assertFalse(directive.isEmpty());
		assertTrue(directive.getAddImports().contains("org.junit.jupiter.api.Assertions"), //$NON-NLS-1$
				"Replacement FQN should be addImport"); //$NON-NLS-1$
		assertTrue(directive.getRemoveImports().contains("org.junit.Assert"), //$NON-NLS-1$
				"Source FQN not in replacement should be removeImport"); //$NON-NLS-1$
	}
	
	@Test
	public void testInferFromFqnPatternsReplaceStaticImport() {
		ImportDirective directive = ImportDirective.inferFromFqnPatterns(
				"org.junit.Assert.assertEquals($expected, $actual)", //$NON-NLS-1$
				List.of("org.junit.jupiter.api.Assertions.assertEquals($expected, $actual)")); //$NON-NLS-1$
		assertFalse(directive.getReplaceStaticImports().isEmpty(),
				"Should infer replaceStaticImport from matching method names"); //$NON-NLS-1$
		assertEquals("org.junit.jupiter.api.Assertions", //$NON-NLS-1$
				directive.getReplaceStaticImports().get("org.junit.Assert")); //$NON-NLS-1$
	}
	
	@Test
	public void testInferFromFqnPatternsNoFqns() {
		ImportDirective directive = ImportDirective.inferFromFqnPatterns(
				"Assert.assertEquals($a, $b)", //$NON-NLS-1$
				List.of("Assertions.assertEquals($a, $b)")); //$NON-NLS-1$
		assertTrue(directive.isEmpty(),
				"Short names should not produce any import directives"); //$NON-NLS-1$
	}
	
	@Test
	public void testInferFromFqnPatternsOnlyReplacement() {
		ImportDirective directive = ImportDirective.inferFromFqnPatterns(
				"$x.equals($y)", //$NON-NLS-1$
				List.of("java.util.Objects.equals($x, $y)")); //$NON-NLS-1$
		assertFalse(directive.isEmpty());
		assertTrue(directive.getAddImports().contains("java.util.Objects"), //$NON-NLS-1$
				"FQN in replacement should be addImport"); //$NON-NLS-1$
		assertTrue(directive.getRemoveImports().isEmpty(),
				"No FQN in source means no removeImport"); //$NON-NLS-1$
	}
	
	@Test
	public void testInferFromFqnPatternsNullReplacements() {
		ImportDirective directive = ImportDirective.inferFromFqnPatterns(
				"org.junit.Assert.fail()", null); //$NON-NLS-1$
		assertTrue(directive.isEmpty());
	}
	
	@Test
	public void testInferFromFqnPatternsEmptyReplacements() {
		ImportDirective directive = ImportDirective.inferFromFqnPatterns(
				"org.junit.Assert.fail()", List.of()); //$NON-NLS-1$
		assertTrue(directive.isEmpty());
	}
	
	@Test
	public void testInferFromFqnPatternsAnnotationStyle() {
		// Annotation patterns: FQNs after @ sign
		ImportDirective directive = ImportDirective.inferFromFqnPatterns(
				"@org.junit.Before", //$NON-NLS-1$
				List.of("@org.junit.jupiter.api.BeforeEach")); //$NON-NLS-1$
		assertFalse(directive.isEmpty());
		assertTrue(directive.getAddImports().contains("org.junit.jupiter.api.BeforeEach"), //$NON-NLS-1$
				"Annotation FQN in replacement should be addImport"); //$NON-NLS-1$
		assertTrue(directive.getRemoveImports().contains("org.junit.Before"), //$NON-NLS-1$
				"Annotation FQN only in source should be removeImport"); //$NON-NLS-1$
	}
}
