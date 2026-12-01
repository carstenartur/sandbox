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
package org.sandbox.benchmarks.astapi;

import java.util.concurrent.TimeUnit;

import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;
import org.sandbox.ast.api.info.TypeInfo;

/**
 * Benchmarks for TypeInfo creation and query operations.
 * Compares qualified-name checks with fluent queries.
 */
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Warmup(iterations = 3)
@Measurement(iterations = 5)
@Fork(1)
@State(Scope.Benchmark)
public class TypeInfoBenchmark {

	@State(Scope.Thread)
	public static class QueryInputs {
		@Param({ "true", "false" })
		public boolean matching;

		private TypeInfo collectionType;
		private TypeInfo classType;
		private TypeInfo listType;
		private TypeInfo numericType;
		private TypeInfo streamType;
		private TypeInfo optionalType;

		@Setup
		public void setup() {
			collectionType = TypeInfo.Builder.of(matching ? "java.util.ArrayList" : "java.util.Map").build();
			classType = TypeInfo.Builder.of(matching ? "java.lang.String" : "java.lang.Object").build();
			listType = TypeInfo.Builder.of(matching ? "java.util.List" : "java.util.Set").build();
			numericType = TypeInfo.Builder.of(matching ? "int" : "boolean").primitive().build();
			streamType = TypeInfo.Builder.of(matching ? "java.util.stream.Stream" : "java.util.List").build();
			optionalType = TypeInfo.Builder.of(matching ? "java.util.Optional" : "java.lang.String").build();
		}
	}
	
	@Benchmark
	public TypeInfo createSimpleType() {
		return TypeInfo.Builder.of("java.lang.String").build();
	}
	
	@Benchmark
	public TypeInfo createParameterizedType() {
		TypeInfo stringType = TypeInfo.Builder.of("java.lang.String").build();
		return TypeInfo.Builder.of("java.util.List")
			.addTypeArgument(stringType)
			.build();
	}
	
	@Benchmark
	public boolean queryIsCollection(QueryInputs inputs) {
		return inputs.collectionType.isCollection();
	}
	
	@Benchmark
	public boolean queryIsClass(QueryInputs inputs) {
		return inputs.classType.is(String.class);
	}
	
	@Benchmark
	public boolean oldStyleTypeCheck(QueryInputs inputs) {
		String qualifiedName = inputs.listType.qualifiedName();
		// Old style: manual string comparison
		return qualifiedName.equals("java.util.List") ||
			   qualifiedName.equals("java.util.ArrayList") ||
			   qualifiedName.equals("java.util.LinkedList");
	}
	
	@Benchmark
	public boolean newStyleTypeCheck(QueryInputs inputs) {
		return inputs.listType.isList();
	}
	
	@Benchmark
	public boolean queryIsNumeric(QueryInputs inputs) {
		return inputs.numericType.isNumeric();
	}
	
	@Benchmark
	public boolean queryIsStream(QueryInputs inputs) {
		return inputs.streamType.isStream();
	}
	
	@Benchmark
	public boolean queryIsOptional(QueryInputs inputs) {
		return inputs.optionalType.isOptional();
	}
}
