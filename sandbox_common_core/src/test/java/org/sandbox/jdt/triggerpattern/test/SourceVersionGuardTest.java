/*******************************************************************************
 * Copyright (c) 2026 Carsten Hammer and others.
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0, available at
 * https://www.eclipse.org/legal/epl-2.0/
 * SPDX-License-Identifier: EPL-2.0
 *******************************************************************************/
package org.sandbox.jdt.triggerpattern.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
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
import org.junit.jupiter.params.provider.ValueSource;
import org.sandbox.jdt.triggerpattern.api.BatchTransformationProcessor;
import org.sandbox.jdt.triggerpattern.api.BatchTransformationProcessor.TransformationResult;
import org.sandbox.jdt.triggerpattern.api.GuardContext;
import org.sandbox.jdt.triggerpattern.api.GuardExpression;
import org.sandbox.jdt.triggerpattern.api.GuardFunction;
import org.sandbox.jdt.triggerpattern.api.Match;
import org.sandbox.jdt.triggerpattern.internal.BuiltInGuardRegistration;
import org.sandbox.jdt.triggerpattern.internal.HintFileParser;

class SourceVersionGuardTest {
	private Function<String, GuardFunction> previous;

	@BeforeEach
	void registerGuards() {
		previous= GuardExpression.getGuardFunctionResolver();
		Map<String, GuardFunction> guards= new HashMap<>();
		BuiltInGuardRegistration.registerAll(guards);
		GuardExpression.setGuardFunctionResolver(guards::get);
	}

	@AfterEach
	void restoreGuards() {
		GuardExpression.setGuardFunctionResolver(previous);
	}

	@ParameterizedTest
	@ValueSource(strings= {
			"sourceVersionGE(bad)", "!sourceVersionGE(bad)", //$NON-NLS-1$ //$NON-NLS-2$
			"sourceVersionLE(bad)", "!sourceVersionLE(bad)", //$NON-NLS-1$ //$NON-NLS-2$
			"sourceVersionBetween(bad, 17)", "!sourceVersionBetween(7, bad)", //$NON-NLS-1$ //$NON-NLS-2$
			"sourceVersionGE(0)", "sourceVersionGE(\"-1\")", "!sourceVersionGE(NaN)", "sourceVersionLE(Infinity)", //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
			"sourceVersionGE(1.17)", "sourceVersionGE(17.5)", //$NON-NLS-1$ //$NON-NLS-2$
			"!sourceVersionBetween(17, 11)", "sourceVersionGE(\"bad\")", "sourceVersionGE(\"\")", //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
			"!sourceVersionGE()", "sourceVersionGE(8, 17)", "!sourceVersionBetween(11)" }) //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
	void invalidOperandsCannotAuthorizeRewrites(String guard) throws Exception {
		var results= process("1.8", guard); //$NON-NLS-1$
		assertEquals(1, results.size());
		assertTrue(results.getFirst().isSemanticUnknown());
		assertFalse(results.getFirst().hasRewrite());
	}

	@ParameterizedTest
	@ValueSource(strings= { "sourceVersionGE", "sourceVersionLE", "sourceVersionBetween" }) //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
	void missingArgumentArrayIsSemanticallyUnknown(String guardName) {
		CompilationUnit unit= AST.newAST(AST.getJLSLatest(), false).newCompilationUnit();
		GuardContext context= GuardContext.fromMatch(new Match(unit, Map.of(), 0, 0), unit,
				Map.of(JavaCore.COMPILER_SOURCE, "17")); //$NON-NLS-1$
		GuardFunction guard= GuardExpression.getGuardFunctionResolver().apply(guardName);

		assertFalse(guard.evaluate(context, (Object[]) null));
		assertTrue(context.hasUnknownSemanticRequirements());
	}

	@ParameterizedTest
	@CsvSource(delimiter= '|', value= {
			"1.8 | sourceVersionGE(1.8)", "1.8 | !sourceVersionGE(11)", //$NON-NLS-1$ //$NON-NLS-2$
			"11 | sourceVersionBetween(11, 17)", "17 | sourceVersionBetween(11, 17)", //$NON-NLS-1$ //$NON-NLS-2$
			"17 | sourceVersionBetween(17, 17)", "17 | sourceVersionLE(17)", //$NON-NLS-1$ //$NON-NLS-2$
			"17 | sourceVersionLE(2147483648)", "17 | sourceVersionLE(\"17\")" }) //$NON-NLS-1$ //$NON-NLS-2$
	void validVersionsAuthorizeMatchingRewrites(String sourceVersion, String guard) throws Exception {
		var results= process(sourceVersion, guard);
		assertEquals(1, results.size());
		assertFalse(results.getFirst().isSemanticUnknown());
		assertEquals("x", results.getFirst().replacement()); //$NON-NLS-1$
	}

	@Test
	void longVersionsAreOrderedByMagnitude() throws Exception {
		String shorter= "9".repeat(128); //$NON-NLS-1$
		String prefix= "1".repeat(128); //$NON-NLS-1$
		String lower= prefix + "0"; //$NON-NLS-1$
		String upper= prefix + "1"; //$NON-NLS-1$

		assertTrue(process(shorter, "sourceVersionGE(" + lower + ")").isEmpty()); //$NON-NLS-1$ //$NON-NLS-2$
		assertTrue(process(lower, "sourceVersionGE(" + upper + ")").isEmpty()); //$NON-NLS-1$ //$NON-NLS-2$
		assertEquals("x", process(upper, "sourceVersionBetween(" + lower + ", " + upper + ")") //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
				.getFirst().replacement());
	}

	private static List<TransformationResult> process(String sourceVersion, String guard) throws Exception {
		var hints= new HintFileParser().parse(("<!binding-policy: required>%n" //$NON-NLS-1$
				+ "$x + 0 :: %s%n" //$NON-NLS-1$
				+ "=> $x%n" //$NON-NLS-1$
				+ ";;%n").formatted(guard)); //$NON-NLS-1$
		ASTParser parser= ASTParser.newParser(AST.getJLSLatest());
		parser.setSource("class Example { int m(int x) { return x + 0; } }".toCharArray()); //$NON-NLS-1$
		CompilationUnit unit= (CompilationUnit) parser.createAST(null);
		return new BatchTransformationProcessor(hints).process(unit, Map.of(JavaCore.COMPILER_SOURCE, sourceVersion));
	}
}
