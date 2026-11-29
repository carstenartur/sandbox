/*******************************************************************************
 * Copyright (c) 2026 Carsten Hammer and others.
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0, available at
 * https://www.eclipse.org/legal/epl-2.0/
 * SPDX-License-Identifier: EPL-2.0
 *******************************************************************************/
package org.sandbox.jdt.triggerpattern.internal;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.eclipse.jdt.core.JavaCore;
import org.eclipse.jdt.core.dom.AST;
import org.eclipse.jdt.core.dom.ASTParser;
import org.eclipse.jdt.core.dom.CompilationUnit;
import org.eclipse.jdt.core.dom.MethodDeclaration;
import org.eclipse.jdt.core.dom.ReturnStatement;
import org.eclipse.jdt.core.dom.SingleVariableDeclaration;
import org.eclipse.jdt.core.dom.TypeDeclaration;
import org.junit.jupiter.api.Test;
import org.sandbox.jdt.triggerpattern.api.GuardContext;
import org.sandbox.jdt.triggerpattern.api.GuardExpression;
import org.sandbox.jdt.triggerpattern.api.GuardExpression.FunctionCall;
import org.sandbox.jdt.triggerpattern.api.GuardExpression.Not;
import org.sandbox.jdt.triggerpattern.api.GuardExpression.TruthValue;
import org.sandbox.jdt.triggerpattern.api.GuardFunction;
import org.sandbox.jdt.triggerpattern.api.Match;

class ArrayTypeGuardTest {

	@Test
	void defaultRegistrationPreservesArrayRankAndComponentHierarchy() {
		Map<String, GuardFunction> guards= new HashMap<>();
		BuiltInGuards.registerAll(guards);
		GuardFunction instanceOf= guards.get("instanceof"); //$NON-NLS-1$
		GuardContext context= resolvedArrayContext();
		assertAll(() -> assertArrayRank(instanceOf, context),
				() -> assertTrue(instanceOf.evaluate(context, "$reference", "java.lang.Number[]")), //$NON-NLS-1$ //$NON-NLS-2$
				() -> assertTrue(instanceOf.evaluate(context, "$references", "java.lang.Number[][]"))); //$NON-NLS-1$ //$NON-NLS-2$
	}

	@Test
	void defaultRegistrationRecordsMissingInstanceOfOperands() {
		Map<String, GuardFunction> guards= new HashMap<>();
		BuiltInGuards.registerAll(guards);
		GuardFunction instanceOf= guards.get("instanceof"); //$NON-NLS-1$
		GuardContext context= resolvedArrayContext();
		assertAll(() -> assertMissingOperand(instanceOf, context, (Object[]) null),
				() -> assertMissingOperand(instanceOf, context, null, "int[]"), //$NON-NLS-1$
				() -> assertMissingOperand(instanceOf, context, "$primitive", null), //$NON-NLS-1$
				() -> assertMissingOperand(instanceOf, context, "$primitive", "\"\"")); //$NON-NLS-1$ //$NON-NLS-2$
	}

	@Test
	void negatedInstanceOfWithMissingTypeRemainsUnknown() {
		Map<String, GuardFunction> guards= new HashMap<>();
		BuiltInGuards.registerAll(guards);
		var previous= GuardExpression.getGuardFunctionResolver();
		try {
			GuardExpression.setGuardFunctionResolver(guards::get);
			var negated= new Not(new FunctionCall("instanceof", List.of("$primitive"))); //$NON-NLS-1$ //$NON-NLS-2$
			assertEquals(TruthValue.UNKNOWN, negated.evaluateDetailed(resolvedArrayContext()).truthValue());
		} finally {
			GuardExpression.setGuardFunctionResolver(previous);
		}
	}

	@Test
	void productionRegistrationPreservesArrayRankAndExactComponentName() {
		Map<String, GuardFunction> guards= new HashMap<>();
		BuiltInGuardRegistration.registerAll(guards);
		GuardFunction instanceOf= guards.get("instanceof"); //$NON-NLS-1$
		GuardContext context= resolvedArrayContext();
		assertAll(() -> assertArrayRank(instanceOf, context),
				() -> assertFalse(instanceOf.evaluate(context, "$reference", "java.lang.Number[]")), //$NON-NLS-1$ //$NON-NLS-2$
				() -> assertFalse(instanceOf.evaluate(context, "$references", "java.lang.Number[][]")), //$NON-NLS-1$ //$NON-NLS-2$
				() -> assertFalse(context.hasUnknownSemanticRequirements()));
	}

	@Test
	void parsesEveryDimensionOfInfixArrayTypes() {
		var parser= new GuardExpressionParser();
		var expression= assertDoesNotThrow(() -> parser.parse("$value instanceof java.lang.String[][]")); //$NON-NLS-1$
		assertEquals(new FunctionCall("instanceof", List.of("$value", "java.lang.String[][]")), expression); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
		assertEquals(new FunctionCall("instanceof", List.of("$value", "int[][]")), //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
				parser.parse("$value instanceof int[] []")); //$NON-NLS-1$
	}

	private static void assertMissingOperand(GuardFunction guard, GuardContext context, Object... arguments) {
		int previousCount= context.unknownSemanticRequirementCount();
		assertFalse(guard.evaluate(context, arguments));
		assertEquals(previousCount + 1, context.unknownSemanticRequirementCount());
	}

	private static void assertArrayRank(GuardFunction instanceOf, GuardContext context) {
		assertAll(
				() -> assertTrue(instanceOf.evaluate(context, "$reference", "java.lang.Integer[]")), //$NON-NLS-1$ //$NON-NLS-2$
				() -> assertFalse(instanceOf.evaluate(context, "$reference", "java.lang.Integer[][]")), //$NON-NLS-1$ //$NON-NLS-2$
				() -> assertTrue(instanceOf.evaluate(context, "$references", "\"java.lang.Integer[][]\"")), //$NON-NLS-1$ //$NON-NLS-2$
				() -> assertFalse(instanceOf.evaluate(context, "$references", "java.lang.Integer[]")), //$NON-NLS-1$ //$NON-NLS-2$
				() -> assertTrue(instanceOf.evaluate(context, "$primitive", "int[]")), //$NON-NLS-1$ //$NON-NLS-2$
				() -> assertFalse(instanceOf.evaluate(context, "$primitive", "int[][]")), //$NON-NLS-1$ //$NON-NLS-2$
				() -> assertTrue(instanceOf.evaluate(context, "$primitives", "int[][]")), //$NON-NLS-1$ //$NON-NLS-2$
				() -> assertFalse(instanceOf.evaluate(context, "$primitives", "int[]")), //$NON-NLS-1$ //$NON-NLS-2$
				() -> assertFalse(instanceOf.evaluate(context, "$primitives", "long[][]")), //$NON-NLS-1$ //$NON-NLS-2$
				() -> assertFalse(instanceOf.evaluate(context, "$null", "int[]"))); //$NON-NLS-1$ //$NON-NLS-2$
	}

	private static GuardContext resolvedArrayContext() {
		ASTParser parser= ASTParser.newParser(AST.getJLSLatest());
		parser.setSource("""
				class Sample {
					Object test(Integer[] reference, Integer[][] references, int[] primitive, int[][] primitives) {
						return null;
					}
				}
				""".toCharArray()); //$NON-NLS-1$
		Map<String, String> options= JavaCore.getOptions();
		JavaCore.setComplianceOptions(JavaCore.VERSION_25, options);
		parser.setCompilerOptions(options);
		parser.setResolveBindings(true);
		parser.setEnvironment(new String[0], new String[0], new String[0], true);
		parser.setUnitName("Sample.java"); //$NON-NLS-1$
		CompilationUnit unit= (CompilationUnit) parser.createAST(null);
		TypeDeclaration type= (TypeDeclaration) unit.types().getFirst();
		MethodDeclaration method= type.getMethods()[0];
		Map<String, Object> bindings= HashMap.newHashMap(method.parameters().size() + 1);
		for (Object parameter : method.parameters()) {
			var name= ((SingleVariableDeclaration) parameter).getName();
			var binding= name.resolveTypeBinding();
			assertNotNull(binding);
			assertTrue(binding.isArray() && !binding.isRecovered());
			bindings.put("$" + name.getIdentifier(), name); //$NON-NLS-1$
		}
		ReturnStatement statement= (ReturnStatement) method.getBody().statements().getFirst();
		var nullLiteral= statement.getExpression();
		var nullType= nullLiteral.resolveTypeBinding();
		assertNotNull(nullType);
		assertTrue(nullType.isNullType());
		bindings.put("$null", nullLiteral); //$NON-NLS-1$
		return GuardContext.fromMatch(new Match(method, bindings, method.getStartPosition(), method.getLength()), unit);
	}
}
