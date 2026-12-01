/*
 * Copyright (c) 2026 Carsten Hammer.
 *
 * This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License 2.0
 * which accompanies this distribution, and is available at
 * https://www.eclipse.org/legal/epl-2.0/
 *
 * SPDX-License-Identifier: EPL-2.0
 *******************************************************************************/
package org.sandbox.benchmarks.astapi;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Map;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;

class QueryBenchmarkContractTest {

	@ParameterizedTest
	@ValueSource(booleans = { true, false })
	void typeQueriesUseTrialInputs(boolean matching) throws ReflectiveOperationException {
		assertQueries(new TypeInfoBenchmark(), matching, "queryIsCollection", "queryIsClass", "oldStyleTypeCheck",
				"newStyleTypeCheck", "queryIsNumeric", "queryIsStream", "queryIsOptional");
	}

	@ParameterizedTest
	@ValueSource(booleans = { true, false })
	void methodQueriesUseTrialInputs(boolean matching) throws ReflectiveOperationException {
		assertQueries(new MethodInfoBenchmark(), matching, "queryIsMathMax", "queryHasSignature", "oldStyleMathMaxCheck",
				"newStyleMathMaxCheck", "queryIsListAdd");
	}

	@ParameterizedTest
	@ValueSource(booleans = { true, false })
	void patternComparisonsUseTrialInputs(boolean matching) throws ReflectiveOperationException {
		assertQueries(new PatternMatchingStyleBenchmark(), matching, "oldStyleIsMathMax", "newStyleIsMathMax",
				"oldStylePatternDetection", "newStylePatternDetection", "oldStyleModifierChecks", "newStyleModifierChecks");
	}

	@ParameterizedTest
	@ValueSource(booleans = { true, false })
	void wrapperComparisonsUseTrialInputs(boolean matching) throws ReflectiveOperationException {
		assertQueries(new WrapperOverheadBenchmark(), matching, "rawCollectionCheck", "wrapperCollectionCheck",
				"rawTypeComparison", "wrapperTypeComparison");
	}

	@ParameterizedTest
	@CsvSource({ "true, true, true", "false, true, false", "true, false, false", "false, false, false" })
	void streamComparisonsRequireBothConditions(boolean streamType, boolean filterMethod, boolean expected)
			throws ReflectiveOperationException {
		var benchmark = new PatternMatchingStyleBenchmark();
		var parameters = Map.of("streamType", streamType, "filterMethod", filterMethod);
		assertQuery(benchmark, "complexOldStyleCheck", parameters, expected);
		assertQuery(benchmark, "complexNewStyleCheck", parameters, expected);
	}

	private static void assertQueries(Object benchmark, boolean matching, String... methods) throws ReflectiveOperationException {
		for (String method : methods) {
			assertQuery(benchmark, method, Map.of("matching", matching), matching);
		}
	}

	private static void assertQuery(Object benchmark, String name, Map<String, Boolean> parameters, boolean expected)
			throws ReflectiveOperationException {
		Method method = Arrays.stream(benchmark.getClass().getDeclaredMethods())
				.filter(candidate -> candidate.getName().equals(name) && candidate.isAnnotationPresent(Benchmark.class))
				.findFirst().orElseThrow();
		assertEquals(1, method.getParameterCount(), name + " must benchmark trial state");
		Class<?> stateClass = method.getParameterTypes()[0];
		assertNotNull(stateClass.getAnnotation(State.class));
		Object state = stateClass.getConstructor().newInstance();
		for (var parameter : parameters.entrySet()) {
			var field = stateClass.getField(parameter.getKey());
			Param annotation = field.getAnnotation(Param.class);
			assertNotNull(annotation, parameter.getKey());
			assertTrue(Arrays.asList(annotation.value()).contains(parameter.getValue().toString()), parameter.getKey());
			field.setBoolean(state, parameter.getValue());
		}
		Method setup = stateClass.getMethod("setup");
		Setup annotation = setup.getAnnotation(Setup.class);
		assertNotNull(annotation);
		assertEquals(Level.Trial, annotation.value());
		setup.invoke(state);
		assertEquals(expected, method.invoke(benchmark, state), name);
	}
}
