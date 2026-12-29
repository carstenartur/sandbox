/* SPDX-License-Identifier: EPL-2.0 */
package cases;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;

import org.junit.jupiter.api.Test;

// A custom rule in a different class must not block this migration.
public class Issue1167ControlTest {
	@Test
	public void simpleTestCanMigrate() {
		assertEquals("open", List.of("open", "close").getFirst(), "first event");
	}
}
