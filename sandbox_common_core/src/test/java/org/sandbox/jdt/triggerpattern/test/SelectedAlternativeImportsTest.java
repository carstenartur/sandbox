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
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import org.eclipse.jdt.core.JavaCore;
import org.eclipse.jdt.core.dom.AST;
import org.eclipse.jdt.core.dom.ASTParser;
import org.eclipse.jdt.core.dom.CompilationUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.sandbox.jdt.triggerpattern.api.BatchTransformationProcessor;
import org.sandbox.jdt.triggerpattern.api.DryRunReporter;
import org.sandbox.jdt.triggerpattern.api.GuardFunction;
import org.sandbox.jdt.triggerpattern.api.GuardFunctionResolverHolder;
import org.sandbox.jdt.triggerpattern.api.HintFile;
import org.sandbox.jdt.triggerpattern.api.ImportDirective;
import org.sandbox.jdt.triggerpattern.api.RewriteAlternative;
import org.sandbox.jdt.triggerpattern.api.TransformationRule;
import org.sandbox.jdt.triggerpattern.internal.BuiltInGuards;
import org.sandbox.jdt.triggerpattern.internal.HintFileParser;

class SelectedAlternativeImportsTest {

	private Function<String, GuardFunction> previousResolver;

	@BeforeEach
	void registerGuards() {
		previousResolver= GuardFunctionResolverHolder.getResolver();
		Map<String, GuardFunction> guards= new HashMap<>();
		BuiltInGuards.registerAll(guards);
		GuardFunctionResolverHolder.setResolver(guards::get);
	}

	@AfterEach
	void restoreGuards() {
		GuardFunctionResolverHolder.setResolver(previousResolver);
	}

	@ParameterizedTest
	@CsvSource({ "17,java.lang.Integer", "25,java.lang.Long" })
	void batchAndPreviewOnlyImportSelectedAlternative(String sourceVersion, String expectedType) throws Exception {
		HintFile hints= new HintFileParser().parse("""
				$x + 0
				=> java.lang.Integer.valueOf($x) :: sourceVersionLE(17)
				=> java.lang.Long.valueOf($x) :: sourceVersionGE(21)
				=> missing.unavailable.Fallback.valueOf($x) :: otherwise
				;;
				""");
		CompilationUnit cu= parseBound("1 + 0");
		Map<String, String> options= Map.of(JavaCore.COMPILER_SOURCE, sourceVersion);
		var results= new BatchTransformationProcessor(hints).process(cu, options);
		var previews= new DryRunReporter().analyze(cu, hints.getRules(), options);
		assertEquals(1, results.size());
		assertEquals(1, previews.size());
		assertAll(
				() -> assertEquals(expectedType + ".valueOf(1)", results.getFirst().replacement()),
				() -> assertEquals(List.of(expectedType), results.getFirst().importDirective().getAddImports()),
				() -> assertEquals(expectedType + ".valueOf(1)", previews.getFirst().suggestedReplacement()),
				() -> assertEquals(List.of(expectedType), previews.getFirst().importDirective().getAddImports()));
	}

	@Test
	void selectedAlternativeControlsStaticImportReplacement() throws Exception {
		HintFile hints= staticAlternatives();
		var imports= process(hints).importDirective();
		assertAll(
				() -> assertEquals(List.of("java.lang.Long"), imports.getAddImports()),
				() -> assertEquals(Map.of("java.lang.Integer", "java.lang.Long"), imports.getReplaceStaticImports()));
	}

	@ParameterizedTest
	@CsvSource({ "false,false", "false,true", "true,false", "true,true" })
	void explicitDirectivesSurviveSelectionAndRuleSnapshot(boolean inferred, boolean merged) throws Exception {
		HintFile hints= staticAlternatives();
		TransformationRule rule= hints.getRules().getFirst();
		ImportDirective imports= inferred
				? ImportDirective.inferFromFqnPatterns(rule.sourcePattern().getValue(),
						rule.alternatives().stream().map(RewriteAlternative::replacementPattern).toList())
				: new ImportDirective();
		ImportDirective explicit= merged ? new ImportDirective() : imports;
		// An explicit request can name a type that also occurs in an unselected alternative.
		explicit.addImport("java.lang.Double");
		explicit.removeImport("old.Removed");
		explicit.addStaticImport("explicit.Static.keep");
		explicit.removeStaticImport("old.Static.remove");
		explicit.replaceStaticImport("java.lang.Integer", "explicit.Override");
		if (merged) {
			imports.merge(explicit);
			explicit.addImport("after.Merge");
			explicit.removeImport("after.Removal");
			explicit.addStaticImport("after.Static.added");
			explicit.removeStaticImport("after.Static.removed");
			explicit.replaceStaticImport("java.lang.Integer", "after.MergeOverride");
		}
		HintFile explicitHints= new HintFile();
		explicitHints.addRule(new TransformationRule(null, null, rule.sourcePattern(), rule.sourceGuard(),
				rule.alternatives(), imports, null));
		imports.addImport("late.Mutation");
		imports.replaceStaticImport("java.lang.Integer", "late.Override");
		var previews= new DryRunReporter().analyze(parseBound("java.lang.Integer.valueOf(1)"),
				explicitHints.getRules(), Map.of(JavaCore.COMPILER_SOURCE, "17"));
		assertEquals(1, previews.size());
		assertAll(
				() -> assertExplicitDirectives(process(explicitHints).importDirective(), inferred),
				() -> assertExplicitDirectives(previews.getFirst().importDirective(), inferred));
	}

	private void assertExplicitDirectives(ImportDirective actual, boolean inferred) {
		assertAll(
				() -> assertEquals(inferred ? List.of("java.lang.Long", "java.lang.Double") : List.of("java.lang.Double"),
						actual.getAddImports()),
				() -> assertEquals(inferred ? Set.of("java.lang.Integer", "old.Removed") : Set.of("old.Removed"),
						Set.copyOf(actual.getRemoveImports())),
				() -> assertEquals(List.of("explicit.Static.keep"), actual.getAddStaticImports()),
				() -> assertEquals(List.of("old.Static.remove"), actual.getRemoveStaticImports()),
				() -> assertEquals(Map.of("java.lang.Integer", "explicit.Override"), actual.getReplaceStaticImports()),
				() -> assertFalse(actual.getAddImports().contains("late.Mutation")));
	}

	@Test
	void inferredSelfMergeCopiesOriginalPayloadAndReadOnlyRuleRejectsFurtherMerges() throws Exception {
		TransformationRule rule= staticAlternatives().getRules().getFirst();
		ImportDirective imports= ImportDirective.inferFromFqnPatterns(rule.sourcePattern().getValue(),
				rule.alternatives().stream().map(RewriteAlternative::replacementPattern).toList());
		imports.addImport("explicit.Keep");
		List<String> expected= new ArrayList<>(List.of("java.lang.Long", "explicit.Keep"));
		expected.addAll(imports.getAddImports());
		imports.merge(null);
		imports.merge(imports);
		HintFile hints= new HintFile();
		hints.addRule(new TransformationRule(null, null, rule.sourcePattern(), rule.sourceGuard(),
				rule.alternatives(), imports, null));
		ImportDirective captured= hints.getRules().getFirst().getImportDirective();
		ImportDirective blocked= new ImportDirective(List.of("blocked.Import"), null, null, null);
		captured.merge(null);
		assertThrows(UnsupportedOperationException.class, () -> captured.merge(blocked));
		assertThrows(UnsupportedOperationException.class, () -> captured.merge(captured));
		var previews= new DryRunReporter().analyze(parseBound("java.lang.Integer.valueOf(1)"),
				hints.getRules(), Map.of(JavaCore.COMPILER_SOURCE, "17"));
		assertAll(
				() -> assertEquals(expected, process(hints).importDirective().getAddImports()),
				() -> assertEquals(expected, previews.getFirst().importDirective().getAddImports()));
	}

	private HintFile staticAlternatives() throws Exception {
		return new HintFileParser().parse("""
				java.lang.Integer.valueOf($x)
				=> java.lang.Long.valueOf($x) :: sourceVersionGE(8)
				=> java.lang.Double.valueOf($x) :: otherwise
				;;
				""");
	}

	private BatchTransformationProcessor.TransformationResult process(HintFile hints) {
		var results= new BatchTransformationProcessor(hints).process(parseBound("java.lang.Integer.valueOf(1)"),
				Map.of(JavaCore.COMPILER_SOURCE, "17"));
		assertEquals(1, results.size());
		assertEquals("java.lang.Long.valueOf(1)", results.getFirst().replacement());
		return results.getFirst();
	}

	private CompilationUnit parseBound(String expression) {
		ASTParser parser= ASTParser.newParser(AST.getJLSLatest());
		parser.setSource(("class Sample { Number value = " + expression + "; }").toCharArray());
		parser.setKind(ASTParser.K_COMPILATION_UNIT);
		parser.setCompilerOptions(Map.of(JavaCore.COMPILER_SOURCE, "17"));
		parser.setEnvironment(null, null, null, true);
		parser.setUnitName("Sample.java");
		parser.setResolveBindings(true);
		return (CompilationUnit) parser.createAST(null);
	}
}
