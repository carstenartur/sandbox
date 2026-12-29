/*
 * Copyright (c) 2026 Carsten Hammer and others.
 * SPDX-License-Identifier: EPL-2.0
 *******************************************************************************/
package cases;

import static org.junit.Assert.assertEquals;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;

@RunWith(Parameterized.class)
public class Issue1126Test extends Issue1126Rows {
	public Issue1126Test(int number, String bits) {
		super(number, bits);
	}

	@Test
	public void usesInheritedRows() {
		assertEquals(bits, Integer.toBinaryString(number));
	}
}
