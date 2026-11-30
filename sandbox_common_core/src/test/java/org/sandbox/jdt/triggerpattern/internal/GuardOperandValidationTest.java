/*******************************************************************************
 * Copyright (c) 2026 Carsten Hammer and others.
 *
 * This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License 2.0
 * which accompanies this distribution, and is available at
 * https://www.eclipse.org/legal/epl-2.0/
 *
 * SPDX-License-Identifier: EPL-2.0
 *******************************************************************************/
package org.sandbox.jdt.triggerpattern.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.eclipse.jdt.core.JavaCore;
import org.eclipse.jdt.core.dom.AST;
import org.eclipse.jdt.core.dom.ASTParser;
import org.eclipse.jdt.core.dom.CompilationUnit;
import org.eclipse.jdt.core.dom.Expression;
import org.eclipse.jdt.core.dom.MethodDeclaration;
import org.eclipse.jdt.core.dom.TypeDeclaration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.sandbox.jdt.triggerpattern.api.BatchTransformationProcessor;
import org.sandbox.jdt.triggerpattern.api.BatchTransformationProcessor.TransformationResult;
import org.sandbox.jdt.triggerpattern.api.GuardContext;
import org.sandbox.jdt.triggerpattern.api.GuardContext.UnknownSemanticRequirement;
import org.sandbox.jdt.triggerpattern.api.GuardFunction;
import org.sandbox.jdt.triggerpattern.api.GuardFunctionResolverHolder;
import org.sandbox.jdt.triggerpattern.api.Match;
import org.sandbox.jdt.triggerpattern.api.SemanticRewritePlan;
import org.sandbox.jdt.triggerpattern.api.SemanticRewritePlan.NodeKey;

class GuardOperandValidationTest {

	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			instanceof | !instanceof($x)
			instanceof | !instanceof($x, " ")
			subtypeOf | !subtypeOf($x)
			genericTypeIs | !genericTypeIs($x, 0)
			genericTypeIs | !genericTypeIs($x, invalid, "String")
			matchesAny | !matchesAny()
			matchesNone | matchesNone()
			contains | !contains()
			notContains | notContains()
			hasNoSideEffect | !hasNoSideEffect()
			isStableValue | !isStableValue()
			plannedRole | !plannedRole()
			plannedRelationCount | !plannedRelationCount("kind", invalid)
			plannedRelationCount | plannedRelationCount("", 0)
			plannedRole | !plannedRole("", "kind")
			plannedValue | !plannedValue(" ", "")
			plannedNodeValue | !plannedNodeValue("key", "")
			plannedRelation | !plannedRelation("kind", " ")
			plannedRelationValue | !plannedRelationValue("kind", "", "key", null)
			plannedRelationValue | !plannedRelationValue("kind", $x, "", "")
			isNullable | !isNullable($x, invalid)
			paramCount | !paramCount(invalid)
			argsCount | !argsCount($x, invalid)
			methodNameMatches | !methodNameMatches($x, "[")
			isInLoop | !isInLoop("extra")
			isInConstructor | !isInConstructor("extra")
			isAssignedToLocalVariable | !isAssignedToLocalVariable("extra")
			""") //$NON-NLS-1$
	void malformedGuardsCannotAuthorizeStrictRewrites(String guardName, String expression) throws Exception {
		assertMalformedGuard(guardName, expression);
	}

	@ParameterizedTest
	@MethodSource("guardsRequiringArguments") //$NON-NLS-1$
	void omittedRequiredArgumentsCannotAuthorizeStrictRewrites(String guardName) throws Exception {
		assertMalformedGuard(guardName, "!" + guardName + "()"); //$NON-NLS-1$ //$NON-NLS-2$
	}

	private static void assertMalformedGuard(String guardName, String expression) throws Exception {
		List<TransformationResult> results= process(expression);

		assertEquals(1, results.size());
		TransformationResult result= results.getFirst();
		assertTrue(result.isSemanticUnknown());
		assertFalse(result.hasRewrite());
		assertEquals(List.of(guardName), result.unknownSemanticRequirements().stream()
				.map(UnknownSemanticRequirement::guardName).toList());
	}

	@ParameterizedTest
	@ValueSource(strings = {
			"!instanceof($x, \"String\")", //$NON-NLS-1$
			"!instanceof($absent, \"String\")", //$NON-NLS-1$
			"!subtypeOf($x, \"java.lang.Number\")", //$NON-NLS-1$
			"!genericTypeIs($x, 0, \"String\")", //$NON-NLS-1$
			"matchesNone($absent)", //$NON-NLS-1$
			"matchesAny($x, \"value\", \"\")", //$NON-NLS-1$
			"contains(\"\")", //$NON-NLS-1$
			"!notContains(\"\")", //$NON-NLS-1$
			"!contains($absent, \"text\")", //$NON-NLS-1$
			"plannedRelationCount(\"kind\", 0)", //$NON-NLS-1$
			"!plannedRole($absent, \"kind\")", //$NON-NLS-1$
			"!plannedNodeValue(\"key\", $absent)", //$NON-NLS-1$
			"!plannedRelation(\"kind\", $absent)", //$NON-NLS-1$
			"!plannedRelationValue(\"kind\", $absent, \"key\", null)", //$NON-NLS-1$
			"!isNullable($x)", //$NON-NLS-1$
			"!isNullable($x, 2147483647)", //$NON-NLS-1$
			"!isInLoop()", //$NON-NLS-1$
			"!isInConstructor()", //$NON-NLS-1$
			"!isAssignedToLocalVariable()", //$NON-NLS-1$
			"!isPublic()", //$NON-NLS-1$
			"inPackage(\"\")", //$NON-NLS-1$
			"parentMatches(\"\")", //$NON-NLS-1$
			"!methodNameMatches($x, \"\")", //$NON-NLS-1$
			"paramCount(1)", //$NON-NLS-1$
			"argsCount($absent$, 0)", //$NON-NLS-1$
			"!isStatic($absent)", //$NON-NLS-1$
			"otherwise" //$NON-NLS-1$
	})
	void wellFormedGuardsKeepTheirMatchSemantics(String expression) throws Exception {
		List<TransformationResult> results= process(expression);

		assertEquals(1, results.size());
		assertFalse(results.getFirst().isSemanticUnknown());
		assertEquals("value", results.getFirst().replacement()); //$NON-NLS-1$
	}

	@ParameterizedTest
	@MethodSource("malformedOperands") //$NON-NLS-1$
	void bothRegistrationsReportInvalidOperands(String guardName, Object[] operands) {
		Map<String, GuardFunction> guards= new HashMap<>();
		BuiltInGuards.registerAll(guards);
		assertUnknown(guards.get(guardName), guardName, operands);

		BuiltInGuardRegistration.registerAll(guards);
		assertUnknown(guards.get(guardName), guardName, operands);
	}

	@ParameterizedTest
	@MethodSource("malformedPlanOperands") //$NON-NLS-1$
	void planGuardsReportInvalidOperands(String guardName, Object[] operands) {
		Map<String, GuardFunction> guards= new HashMap<>();
		BuiltInGuardRegistration.registerAll(guards);

		assertUnknown(guards.get(guardName), guardName, operands);
	}

	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	void malformedNullableThresholdKeepsTheDefaultCompatibilityResult(boolean potentiallyNullable) {
		Map<String, GuardFunction> guards= new HashMap<>();
		BuiltInGuardRegistration.registerAll(guards);
		GuardFunction guard= guards.get("isNullable"); //$NON-NLS-1$
		AST ast= AST.newAST(AST.getJLSLatest(), false);
		Expression node= potentiallyNullable ? ast.newNullLiteral() : ast.newStringLiteral();
		Match match= new Match(node, Map.of("$x", node), 0, 1); //$NON-NLS-1$

		for (String threshold : new String[] { "invalid", null }) { //$NON-NLS-1$
			GuardContext context= GuardContext.fromMatch(match, null);
			assertEquals(potentiallyNullable, guard.evaluate(context, "$x", threshold)); //$NON-NLS-1$
			assertEquals(List.of("isNullable"), context.getUnknownSemanticRequirements().stream() //$NON-NLS-1$
					.map(UnknownSemanticRequirement::guardName).toList());
		}
		GuardContext valid= GuardContext.fromMatch(match, null);
		assertEquals(potentiallyNullable, guard.evaluate(valid, "$x")); //$NON-NLS-1$
		assertTrue(guard.evaluate(valid, "$x", Integer.MIN_VALUE)); //$NON-NLS-1$
		assertFalse(valid.hasUnknownSemanticRequirements());
	}

	@Test
	void planTextValuesCanBeEmptyOrSpellNull() {
		Map<String, GuardFunction> guards= new HashMap<>();
		BuiltInGuardRegistration.registerAll(guards);
		CompilationUnit unit= source();
		TypeDeclaration type= (TypeDeclaration) unit.types().getFirst();
		MethodDeclaration method= (MethodDeclaration) type.bodyDeclarations().getFirst();
		NodeKey key= NodeKey.from(method);
		SemanticRewritePlan plan= SemanticRewritePlan.builder("operand-test") //$NON-NLS-1$
				.putString(key, "empty", "").putString(key, "nullText", "null").build(); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
		GuardContext context= GuardContext.fromMatch(new Match(method, Map.of(), 0, 1), unit, Map.of(), plan);

		GuardFunction guard= guards.get("plannedValue"); //$NON-NLS-1$
		assertTrue(guard.evaluate(context, "empty", "\"\"")); //$NON-NLS-1$ //$NON-NLS-2$
		assertTrue(guard.evaluate(context, "nullText", "null")); //$NON-NLS-1$ //$NON-NLS-2$
		assertFalse(context.hasUnknownSemanticRequirements());
	}

	private static Stream<Arguments> malformedOperands() {
		return Stream.of(
				Arguments.of("instanceof", (Object[]) null), //$NON-NLS-1$
				Arguments.of("instanceof", new Object[] { "$x", null }), //$NON-NLS-1$ //$NON-NLS-2$
				Arguments.of("subtypeOf", new Object[] { null, "Object" }), //$NON-NLS-1$ //$NON-NLS-2$
				Arguments.of("genericTypeIs", new Object[] { "$x", 0, null }), //$NON-NLS-1$ //$NON-NLS-2$
				Arguments.of("genericTypeIs", new Object[] { "$x", -1, "String" }), //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
				Arguments.of("matchesAny", (Object[]) null), //$NON-NLS-1$
				Arguments.of("matchesNone", new Object[] { "$x", null }), //$NON-NLS-1$ //$NON-NLS-2$
				Arguments.of("contains", new Object[] { "$x", null }), //$NON-NLS-1$ //$NON-NLS-2$
				Arguments.of("notContains", (Object[]) null), //$NON-NLS-1$
				Arguments.of("hasNoSideEffect", new Object[] { null }), //$NON-NLS-1$
				Arguments.of("isStableValue", (Object[]) null), //$NON-NLS-1$
				Arguments.of("isNullable", (Object[]) null), //$NON-NLS-1$
				Arguments.of("isNullable", new Object[] { null }), //$NON-NLS-1$
				Arguments.of("isStatic", new Object[] { null }), //$NON-NLS-1$
				Arguments.of("containsAnnotation", new Object[] { "$x", null }), //$NON-NLS-1$ //$NON-NLS-2$
				Arguments.of("parentMatches", (Object[]) null), //$NON-NLS-1$
				Arguments.of("inPackage", new Object[] { null }), //$NON-NLS-1$
				Arguments.of("paramCount", new Object[] { -1 }), //$NON-NLS-1$
				Arguments.of("argsCount", new Object[] { "$x", -1 })); //$NON-NLS-1$ //$NON-NLS-2$
	}

	private static Stream<Arguments> malformedPlanOperands() {
		return Stream.of(
				Arguments.of("plannedRole", (Object[]) null), //$NON-NLS-1$
				Arguments.of("plannedValue", new Object[] { "key", null }), //$NON-NLS-1$ //$NON-NLS-2$
				Arguments.of("plannedRelationCount", new Object[] { "kind", -1 })); //$NON-NLS-1$ //$NON-NLS-2$
	}

	private static Stream<String> guardsRequiringArguments() {
		return Stream.of(
				"isStatic", "isFinal", "isDeprecated", "referencedIn", //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
				"isLiteral", "isNullLiteral", "isCharsetString", "isSingleCharacter", "isRegexp", //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$ //$NON-NLS-5$
				"parentMatches", "inClass", "inPackage", "mode", "methodNameMatches", //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$ //$NON-NLS-5$
				"enclosingClassExtends", "hasSuppressWarnings", "hasField", "paramCount", "hasReturnType", //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$ //$NON-NLS-5$
				"isStringLiteral", "isParameter", "isField", "classOverrides", "isLocalVariable", //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$ //$NON-NLS-5$
				"isAutoCloseable", "argsCount", "isResourceVariable", //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
				"hasAnnotation", "containsAnnotation", "elementKindMatches", "hasModifier"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
	}

	private static void assertUnknown(GuardFunction guard, String guardName, Object[] operands) {
		var node= AST.newAST(AST.getJLSLatest(), false).newNumberLiteral("1"); //$NON-NLS-1$
		GuardContext context= GuardContext.fromMatch(new Match(node, Map.of("$x", node), 0, 1), null); //$NON-NLS-1$
		assertFalse(guard.evaluate(context, operands));
		assertEquals(List.of(guardName), context.getUnknownSemanticRequirements().stream()
				.map(UnknownSemanticRequirement::guardName).toList());
	}

	private static List<TransformationResult> process(String expression) throws Exception {
		Map<String, GuardFunction> guards= new HashMap<>();
		BuiltInGuardRegistration.registerAll(guards);
		var previous= GuardFunctionResolverHolder.getResolver();
		try {
			GuardFunctionResolverHolder.setResolver(guards::get);
			var hints= new HintProgramParser().parseHintFile(
					"<!binding-policy: required>\n$x + 0 :: " + expression + "\n=> $x\n;;"); //$NON-NLS-1$ //$NON-NLS-2$
			return new BatchTransformationProcessor(hints).process(source());
		} finally {
			GuardFunctionResolverHolder.setResolver(previous);
		}
	}

	private static CompilationUnit source() {
		ASTParser parser= ASTParser.newParser(AST.getJLSLatest());
		parser.setSource("class Sample { int test(int value) { return value + 0; } }".toCharArray()); //$NON-NLS-1$
		Map<String, String> options= JavaCore.getOptions();
		JavaCore.setComplianceOptions(JavaCore.VERSION_25, options);
		parser.setCompilerOptions(options);
		parser.setResolveBindings(true);
		parser.setEnvironment(new String[0], new String[0], new String[0], true);
		parser.setUnitName("Sample.java"); //$NON-NLS-1$
		return (CompilationUnit) parser.createAST(null);
	}
}
