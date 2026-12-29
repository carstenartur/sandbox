/*
 * Copyright (c) 2026 Carsten Hammer and others.
 * SPDX-License-Identifier: EPL-2.0
 *******************************************************************************/
package cases;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Locale;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedClass;
import org.junit.jupiter.params.provider.MethodSource;

@ParameterizedClass(name = "{0}")
@MethodSource("rows")
public class Issue1125Test {
	public static Object[][] rows() {
		return new Object[][] { { "north", "NORTH" }, { "east", "EAST" } };
	}

	private final String input;
	private final String expected;
	private String label;
	private int preparations;

	public Issue1125Test(String input, String expected) {
		this.input= input;
		this.expected= expected;
	}

	@BeforeEach
	public void prepareLabel() {
		preparations++;
		label= input.toUpperCase(Locale.ROOT);
	}

	@Test
	public void usesConstructorDataDuringSetup() {
		assertEquals(1, preparations);
		assertEquals(expected, label);
	}
}
