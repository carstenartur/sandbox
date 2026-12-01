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

import java.util.Set;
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
import org.sandbox.ast.api.info.Modifier;
import org.sandbox.ast.api.info.TypeInfo;
import org.sandbox.benchmarks.astapi.MethodInfoBenchmark.QueryInputs;

/**
 * Benchmarks comparing old-style pattern detection with new fluent API.
 * Demonstrates readability and performance trade-offs.
 */
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Warmup(iterations = 3)
@Measurement(iterations = 5)
@Fork(1)
@State(Scope.Benchmark)
public class PatternMatchingStyleBenchmark {
	private static final int PUBLIC_FLAG = 0x0001;
	private static final int STATIC_FLAG = 0x0008;

	@State(Scope.Thread)
	public static class ModifierInputs {
		@Param({ "true", "false" })
		public boolean matching;

		private int flags;
		private Set<Modifier> modifiers;

		@Setup
		public void setup() {
			flags = matching ? PUBLIC_FLAG | STATIC_FLAG : PUBLIC_FLAG;
			modifiers = Modifier.fromJdtFlags(flags);
		}
	}

	@State(Scope.Thread)
	public static class StreamInputs {
		@Param({ "true", "false" })
		public boolean streamType;
		@Param({ "true", "false" })
		public boolean filterMethod;

		private TypeInfo type;
		private String methodName;

		@Setup
		public void setup() {
			type = TypeInfo.Builder.of(streamType ? "java.util.stream.Stream" : "java.util.List").build();
			methodName = filterMethod ? "filter" : "map";
		}
	}
	
	@Benchmark
	public boolean oldStyleIsMathMax(QueryInputs inputs) {
		return MethodInfoBenchmark.matchesMathMax(inputs.mathMax);
	}
	
	@Benchmark
	public boolean newStyleIsMathMax(QueryInputs inputs) {
		return inputs.mathMax.isMathMax();
	}
	
	@Benchmark
	public boolean oldStylePatternDetection(QueryInputs inputs) {
		MethodInfo method = inputs.listAdd;
		TypeInfo declaringType = method.declaringType();
		return declaringType != null && "add".equals(method.name())
				&& isListName(declaringType.qualifiedName()) && method.parameters().size() == 1;
	}

	private static boolean isListName(String name) {
		return "java.util.List".equals(name) || "java.util.ArrayList".equals(name) || "java.util.LinkedList".equals(name);
	}

	@Benchmark
	public boolean newStylePatternDetection(QueryInputs inputs) {
		return inputs.listAdd.isListAdd();
	}
	
	@Benchmark
	public boolean oldStyleModifierChecks(ModifierInputs inputs) {
		int flags = inputs.flags;
		return (flags & PUBLIC_FLAG) != 0 && (flags & STATIC_FLAG) != 0;
	}
	
	@Benchmark
	public boolean newStyleModifierChecks(ModifierInputs inputs) {
		Set<Modifier> modifiers = inputs.modifiers;
		return modifiers.contains(Modifier.PUBLIC) && modifiers.contains(Modifier.STATIC);
	}
	
	@Benchmark
	public boolean complexOldStyleCheck(StreamInputs inputs) {
		String typeName = inputs.type.qualifiedName();
		
		boolean isStreamType = "java.util.stream.Stream".equals(typeName) ||
							   "java.util.stream.IntStream".equals(typeName) ||
							   "java.util.stream.LongStream".equals(typeName) ||
							   "java.util.stream.DoubleStream".equals(typeName);
		
		return isStreamType && "filter".equals(inputs.methodName);
	}
	
	@Benchmark
	public boolean complexNewStyleCheck(StreamInputs inputs) {
		return inputs.type.isStream() && "filter".equals(inputs.methodName);
	}
}
