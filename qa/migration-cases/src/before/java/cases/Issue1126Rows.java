/*
 * Copyright (c) 2026 Carsten Hammer and others.
 * SPDX-License-Identifier: EPL-2.0
 *******************************************************************************/
package cases;

import org.junit.runners.Parameterized.Parameters;

public abstract class Issue1126Rows {
	@Parameters(name = "{0}")
	public static Object[][] rows() {
		return new Object[][] { { 8, "1000" }, { 13, "1101" } };
	}

	protected final int number;
	protected final String bits;

	protected Issue1126Rows(int number, String bits) {
		this.number= number;
		this.bits= bits;
	}
}
