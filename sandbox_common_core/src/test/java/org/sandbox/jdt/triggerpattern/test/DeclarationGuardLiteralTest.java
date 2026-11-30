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
 *     Carsten Hammer
 *******************************************************************************/
package org.sandbox.jdt.triggerpattern.test;

import static org.junit.jupiter.api.Assertions.assertFalse;

import java.util.Map;

import org.eclipse.jdt.core.dom.AST;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.sandbox.jdt.triggerpattern.api.GuardContext;
import org.sandbox.jdt.triggerpattern.api.GuardFunction;
import org.sandbox.jdt.triggerpattern.api.GuardFunctionResolverHolder;
import org.sandbox.jdt.triggerpattern.api.Match;

class DeclarationGuardLiteralTest extends HintRuleTestSupport {

	@ParameterizedTest
	@ValueSource(strings = {
			"hasAnnotation($m, \"Deprecated\")",
			"containsAnnotation($m, \"Deprecated\")",
			"elementKindMatches($m, \"METHOD\")",
			"hasModifier($m, \"PUBLIC\")"
	})
	void quotedDeclarationGuardsMatchTheirDocumentedValues(String guard) throws Exception {
		registerBuiltInGuards();
		String source = "class Test { @Deprecated public void marked() {} }";
		String rule = "void $m() :: %s%n=> void renamed()%n;;%n";
		assertReplacementFragment(parseHint(rule.formatted(guard)), source, "void renamed()");
		assertNoMatch(parseHint(rule.formatted("!" + guard)), source);
	}

	@ParameterizedTest
	@ValueSource(strings = { "hasAnnotation", "containsAnnotation" })
	void annotationGuardUsesTheNearestDeclarationAndExactAnnotationName(String name) throws Exception {
		registerBuiltInGuards();
		String source = "@Deprecated class Test { @java.lang.Deprecated void marked() {} }";
		String rule = "void $m() :: %s(%s, \"%s\")%n=> void renamed()%n;;%n";
		for (String binding : new String[] { "$_", "$m" }) {
			assertReplacementFragment(parseHint(rule.formatted(name, binding, "java.lang.Deprecated")), source, "void renamed()");
			assertNoMatch(parseHint(rule.formatted(name, binding, "Deprecated")), source);
		}
	}

	@ParameterizedTest
	@ValueSource(strings = { "hasAnnotation", "containsAnnotation", "elementKindMatches", "hasModifier" })
	void incompleteDeclarationGuardArgumentsDoNotMatch(String name) {
		registerBuiltInGuards();
		GuardFunction guard = GuardFunctionResolverHolder.getResolver().apply(name);
		var node = AST.newAST(AST.getJLSLatest(), false).newSimpleName("value");
		var context = GuardContext.fromMatch(new Match(node, Map.of("$m", node), 0, 0), null);
		assertFalse(guard.evaluate(context));
		assertFalse(guard.evaluate(context, "$m"));
		assertFalse(guard.evaluate(context, (Object[]) null));
		assertFalse(guard.evaluate(context, null, "PUBLIC"));
		assertFalse(guard.evaluate(context, "$m", null));
		assertFalse(guard.evaluate(context, "$unbound", "PUBLIC"));
	}
}
