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
package org.sandbox.ast.api.info;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.EnumSet;
import java.util.Set;

import org.junit.jupiter.api.Test;

/**
 * Tests for VariableInfo.
 */
class VariableInfoTest {
	
	@Test
	void testSimpleVariable() {
		TypeInfo stringType = TypeInfo.Builder.of("java.lang.String").build();
		VariableInfo variable = VariableInfo.Builder.named("name")
			.type(stringType)
			.build();
		
		assertThat(variable.name()).isEqualTo("name");
		assertThat(variable.type()).isEqualTo(stringType);
		assertThat(variable.modifiers()).isEmpty();
		assertThat(variable.isField()).isFalse();
		assertThat(variable.isParameter()).isFalse();
		assertThat(variable.isRecordComponent()).isFalse();
		assertThat(variable.isLocalVariable()).isTrue();
	}
	
	@Test
	void testFieldVariable() {
		TypeInfo intType = TypeInfo.Builder.of("int").primitive().build();
		VariableInfo variable = VariableInfo.Builder.named("count")
			.type(intType)
			.modifiers(Set.of(Modifier.PRIVATE, Modifier.FINAL))
			.field()
			.build();
		
		assertThat(variable.isField()).isTrue();
		assertThat(variable.isPrivate()).isTrue();
		assertThat(variable.isFinal()).isTrue();
		assertThat(variable.isStatic()).isFalse();
		assertThat(variable.isLocalVariable()).isFalse();
	}
	
	@Test
	void testParameterVariable() {
		TypeInfo stringType = TypeInfo.Builder.of("java.lang.String").build();
		VariableInfo variable = VariableInfo.Builder.named("arg")
			.type(stringType)
			.parameter()
			.build();
		
		assertThat(variable.isParameter()).isTrue();
		assertThat(variable.isField()).isFalse();
		assertThat(variable.isLocalVariable()).isFalse();
	}
	
	@Test
	void testRecordComponentVariable() {
		TypeInfo stringType = TypeInfo.Builder.of("java.lang.String").build();
		VariableInfo variable = VariableInfo.Builder.named("name")
			.type(stringType)
			.recordComponent()
			.build();
		
		assertThat(variable.isRecordComponent()).isTrue();
		assertThat(variable.isField()).isFalse();
		assertThat(variable.isParameter()).isFalse();
		assertThat(variable.isLocalVariable()).isFalse();
	}
	
	@Test
	void testStaticField() {
		TypeInfo stringType = TypeInfo.Builder.of("java.lang.String").build();
		VariableInfo variable = VariableInfo.Builder.named("CONSTANT")
			.type(stringType)
			.modifiers(Set.of(Modifier.PUBLIC, Modifier.STATIC, Modifier.FINAL))
			.field()
			.build();
		
		assertThat(variable.isPublic()).isTrue();
		assertThat(variable.isStatic()).isTrue();
		assertThat(variable.isFinal()).isTrue();
		assertThat(variable.isPrivate()).isFalse();
	}
	
	@Test
	void testHasType_string() {
		TypeInfo listType = TypeInfo.Builder.of("java.util.List").build();
		VariableInfo variable = VariableInfo.Builder.named("items")
			.type(listType)
			.build();
		
		assertThat(variable.hasType("java.util.List")).isTrue();
		assertThat(variable.hasType("java.util.Set")).isFalse();
	}
	
	@Test
	void testHasType_class() {
		TypeInfo stringType = TypeInfo.Builder.of(String.class).build();
		VariableInfo variable = VariableInfo.Builder.named("text")
			.type(stringType)
			.build();
		
		assertThat(variable.hasType(String.class)).isTrue();
		assertThat(variable.hasType(Integer.class)).isFalse();
	}
	
	@Test
	void testHasModifier() {
		VariableInfo variable = VariableInfo.Builder.named("field")
			.type(TypeInfo.Builder.of("int").primitive().build())
			.modifiers(Set.of(Modifier.PRIVATE, Modifier.FINAL))
			.build();
		
		assertThat(variable.hasModifier(Modifier.PRIVATE)).isTrue();
		assertThat(variable.hasModifier(Modifier.FINAL)).isTrue();
		assertThat(variable.hasModifier(Modifier.STATIC)).isFalse();
	}
	
	@Test
	void builderOwnsItsModifiers() {
		EnumSet<Modifier> modifiers = EnumSet.of(Modifier.FINAL);
		VariableInfo.Builder builder = VariableInfo.Builder.named("value")
			.type(TypeInfo.Builder.of(String.class).build()).modifiers(modifiers);
		modifiers.clear();

		assertThat(builder.build().modifiers()).containsExactly(Modifier.FINAL);
	}

	@Test
	void testValidation_nullName() {
		TypeInfo stringType = TypeInfo.Builder.of("java.lang.String").build();
		assertThatThrownBy(() -> new VariableInfo(null, stringType, Set.of(), false, false, false))
			.isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining("Variable name cannot be null");
	}
	
	@Test
	void testValidation_emptyName() {
		TypeInfo stringType = TypeInfo.Builder.of("java.lang.String").build();
		assertThatThrownBy(() -> new VariableInfo("", stringType, Set.of(), false, false, false))
			.isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining("Variable name cannot be empty");
	}
	
	@Test
	void testValidation_nullType() {
		assertThatThrownBy(() -> new VariableInfo("name", null, Set.of(), false, false, false))
			.isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining("Variable type cannot be null");
	}
}
