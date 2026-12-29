/* SPDX-License-Identifier: EPL-2.0 */
package cases;

import static org.junit.Assert.assertEquals;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.MockedStatic;
import org.mockito.Mockito;

public class Issue1123Test {
	static final class Lookup {
		static String value(String key) {
			return "real-" + key;
		}
	}

	private MockedStatic<Lookup> handle;

	@Before
	public void setUp() {
		handle = Mockito.mockStatic(Lookup.class);
		Mockito.when(Lookup.value("a")).thenReturn("A");
		Mockito.when(Lookup.value("b")).thenReturn("B");
	}

	@Test
	public void bothStaticStubsWork() {
		assertEquals("A", Lookup.value("a"));
		assertEquals("B", Lookup.value("b"));
	}

	@After
	public void tearDown() {
		handle.close();
		assertEquals("real-a", Lookup.value("a"));
	}
}
