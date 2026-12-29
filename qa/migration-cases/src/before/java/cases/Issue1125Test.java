/*
 * Copyright (c) 2026 Carsten Hammer and others.
 * SPDX-License-Identifier: EPL-2.0
 *******************************************************************************/
package cases;

import static org.junit.Assert.assertEquals;

import java.util.Locale;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;

@RunWith(Parameterized.class)
public class Issue1125Test {
	@Parameterized.Parameters(name = "{0}")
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

	@Before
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
