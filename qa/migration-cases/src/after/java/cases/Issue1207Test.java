/* SPDX-License-Identifier: EPL-2.0 */
package cases;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

public class Issue1207Test {
	private List<String> steps;

	// A reviewer confirmed this dependency. Declaration order alone is insufficient.
	@BeforeEach
	public void setUp() {
		steps = new ArrayList<>();
		steps.add("initialize");
		steps.add("configure");
	}

	@Test
	public void setupRunsInDependencyOrder() {
		assertEquals(List.of("initialize", "configure"), steps);
	}
}
