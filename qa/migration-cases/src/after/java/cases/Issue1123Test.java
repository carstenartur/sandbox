/* SPDX-License-Identifier: EPL-2.0 */
package cases;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.mockito.Mockito;

public class Issue1123Test {
	static final class Lookup {
		static String value(String key) {
			return "real-" + key;
		}
	}

	private MockedStatic<Lookup> handle;

	@BeforeEach
	public void setUp() {
		handle = Mockito.mockStatic(Lookup.class);
		handle.when(() -> Lookup.value("a")).thenReturn("A");
		handle.when(() -> Lookup.value("b")).thenReturn("B");
	}

	@Test
	public void bothStaticStubsWork() {
		assertEquals("A", Lookup.value("a"));
		assertEquals("B", Lookup.value("b"));
	}

	@AfterEach
	public void tearDown() {
		handle.close();
		assertEquals("real-a", Lookup.value("a"));
	}
}
