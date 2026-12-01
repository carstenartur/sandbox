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
import org.sandbox.ast.api.info.MethodInfo;
import org.sandbox.ast.api.info.ParameterInfo;
import org.sandbox.ast.api.info.TypeInfo;

/**
 * Benchmarks for MethodInfo creation and query operations.
 * Compares old-style method detection with new fluent API.
 */
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Warmup(iterations = 3)
@Measurement(iterations = 5)
@Fork(1)
@State(Scope.Benchmark)
public class MethodInfoBenchmark {

	@State(Scope.Thread)
	public static class QueryInputs {
		@Param({ "true", "false" })
		public boolean matching;

		MethodInfo mathMax;
		MethodInfo listAdd;
		private MethodInfo substring;
		private String[] signatureParameterTypes;

		@Setup
		public void setup() {
			TypeInfo mathType = TypeInfo.Builder.of(matching ? "java.lang.Math" : "java.lang.Integer").build();
			TypeInfo intType = TypeInfo.Builder.of("int").primitive().build();
			TypeInfo endType = matching ? intType : TypeInfo.Builder.of("long").primitive().build();
			TypeInfo stringType = TypeInfo.Builder.of("java.lang.String").build();
			TypeInfo listType = TypeInfo.Builder.of(matching ? "java.util.ArrayList" : "java.util.HashSet").build();
			TypeInfo booleanType = TypeInfo.Builder.of("boolean").primitive().build();

			mathMax = MethodInfo.Builder.named("max").declaringType(mathType).returnType(intType)
					.addParameter(ParameterInfo.of("a", intType)).addParameter(ParameterInfo.of("b", intType)).build();
			substring = MethodInfo.Builder.named("substring").returnType(stringType)
					.addParameter(ParameterInfo.of("start", intType)).addParameter(ParameterInfo.of("end", endType)).build();
			listAdd = MethodInfo.Builder.named("add").declaringType(listType).returnType(booleanType)
					.addParameter(ParameterInfo.of("element", stringType)).build();
			signatureParameterTypes = new String[] { "int", "int" };
		}
	}
	
	@Benchmark
	public MethodInfo createSimpleMethod() {
		TypeInfo returnType = TypeInfo.Builder.of("void").build();
		return MethodInfo.Builder.named("toString")
			.returnType(returnType)
			.build();
	}
	
	@Benchmark
	public boolean queryIsMathMax(QueryInputs inputs) {
		return inputs.mathMax.isMathMax();
	}
	
	@Benchmark
	public boolean queryHasSignature(QueryInputs inputs) {
		return inputs.substring.hasSignature("substring", inputs.signatureParameterTypes);
	}
	
	@Benchmark
	public boolean oldStyleMathMaxCheck(QueryInputs inputs) {
		return matchesMathMax(inputs.mathMax);
	}
	
	@Benchmark
	public boolean newStyleMathMaxCheck(QueryInputs inputs) {
		return inputs.mathMax.isMathMax();
	}
	
	@Benchmark
	public boolean queryIsListAdd(QueryInputs inputs) {
		return inputs.listAdd.isListAdd();
	}

	static boolean matchesMathMax(MethodInfo method) {
		TypeInfo declaringType = method.declaringType();
		return declaringType != null && "max".equals(method.name())
				&& "java.lang.Math".equals(declaringType.qualifiedName()) && method.parameters().size() == 2;
	}
}
