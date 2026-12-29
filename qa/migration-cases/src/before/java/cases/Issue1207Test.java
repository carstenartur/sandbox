/* SPDX-License-Identifier: EPL-2.0 */
package cases;

import static org.junit.Assert.assertEquals;

import java.util.ArrayList;
import java.util.List;

import org.junit.Before;
import org.junit.Test;

public class Issue1207Test {
	private List<String> steps;

	// Deliberately fragile. JUnit 4.13.2 runs first() before second() here,
	// but the API does not guarantee that order within one class.
	@Before
	public void first() {
		steps = new ArrayList<>();
		steps.add("initialize");
	}

	@Before
	public void second() {
		steps.add("configure");
	}

	@Test
	public void setupRunsInDependencyOrder() {
		assertEquals(List.of("initialize", "configure"), steps);
	}
}
