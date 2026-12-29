/*
 * Copyright (c) 2026 Carsten Hammer and others.
 * SPDX-License-Identifier: EPL-2.0
 *******************************************************************************/
package cases;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedClass;
import org.junit.jupiter.params.provider.MethodSource;

@ParameterizedClass(name = "{0}")
@MethodSource("cases.Issue1126Rows#rows")
public class Issue1126Test extends Issue1126Rows {
	public Issue1126Test(int number, String bits) {
		super(number, bits);
	}

	@Test
	public void usesInheritedRows() {
		assertEquals(bits, Integer.toBinaryString(number));
	}
}
