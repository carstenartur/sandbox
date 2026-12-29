/* SPDX-License-Identifier: EPL-2.0 */
package cases;

import static org.junit.Assert.assertEquals;

import java.util.List;

import org.junit.Test;

// A custom rule in a different class must not block this migration.
public class Issue1167ControlTest {
	@Test
	public void simpleTestCanMigrate() {
		assertEquals("first event", "open", List.of("open", "close").getFirst());
	}
}
