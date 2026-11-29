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

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class DeclarationGuardLiteralTest extends HintRuleTestSupport {

	@ParameterizedTest
	@ValueSource(strings = {
			"hasAnnotation($m, \"Deprecated\")",
			"elementKindMatches($m, \"METHOD\")",
			"hasModifier($m, \"PUBLIC\")"
	})
	void quotedDeclarationGuardsMatchTheirDocumentedValues(String guard) throws Exception {
		registerBuiltInGuards();
		String source = "class Test { @Deprecated public void marked() {} }";
		String rule = """
				void $m() :: %s
				=> void renamed()
				;;
				""";
		assertReplacementFragment(parseHint(rule.formatted(guard)), source, "void renamed()");
		assertNoMatch(parseHint(rule.formatted("!" + guard)), source);
	}
}
