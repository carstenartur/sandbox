/*******************************************************************************
 * Copyright (c) 2025 Carsten Hammer and others.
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
package org.sandbox.jdt.internal.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.eclipse.jdt.core.dom.AST;
import org.eclipse.jdt.core.dom.SimpleName;
import org.junit.jupiter.api.Test;

class StatementDispatcherTest {

	@Test
	void checksTypeContextAndAllNodeConditionsBeforeCallingTheHandler() {
		AST ast = AST.newAST(AST.getJLSLatest(), false);
		StatementDispatcher<Boolean, String> dispatcher = StatementDispatcher.<Boolean, String>create()
				.when(SimpleName.class)
				.matching(node -> node.getIdentifier().startsWith("a"))
				.and(Boolean.TRUE::equals)
				.matching(node -> node.getIdentifier().endsWith("z"))
				.thenReturn((node, enabled) -> node.getIdentifier())
				.otherwiseReturn((node, enabled) -> "fallback");

		assertEquals(Optional.of("az"), dispatcher.dispatch(ast.newSimpleName("az"), Boolean.TRUE));
		assertEquals(Optional.of("fallback"), dispatcher.dispatch(ast.newSimpleName("bz"), Boolean.TRUE));
		assertEquals(Optional.of("fallback"), dispatcher.dispatch(ast.newSimpleName("ab"), Boolean.TRUE));
		assertEquals(Optional.of("fallback"), dispatcher.dispatch(ast.newSimpleName("az"), Boolean.FALSE));
		assertEquals(Optional.of("fallback"), dispatcher.dispatch(ast.newNumberLiteral("1"), Boolean.TRUE));
	}

	@Test
	void retainedBuilderKeepsRegisteredHandlersIndependentAndInOrder() {
		AST ast = AST.newAST(AST.getJLSLatest(), false);
		List<String> calls = new ArrayList<>();
		StatementDispatcher<Void, String> dispatcher = StatementDispatcher.create();
		var registration = dispatcher.when(SimpleName.class).matching(node -> node.getIdentifier().startsWith("a"));
		assertSame(dispatcher, registration.thenDo((node, context) -> calls.add(node.getIdentifier())));
		registration.matching(node -> node.getIdentifier().endsWith("z"))
				.thenReturn((node, context) -> "specific");
		dispatcher.when(SimpleName.class).thenReturn((node, context) -> "later");

		assertEquals(Optional.of("specific"), dispatcher.dispatch(ast.newSimpleName("az"), null));
		assertEquals(Optional.of("later"), dispatcher.dispatch(ast.newSimpleName("ab"), null));
		assertEquals(Optional.of("later"), dispatcher.dispatch(ast.newSimpleName("bz"), null));
		assertEquals(List.of("az", "ab"), calls);
	}
}
