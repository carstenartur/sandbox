/* SPDX-License-Identifier: EPL-2.0 */
package cases;

import static org.junit.Assert.assertEquals;

import java.util.ArrayList;
import java.util.List;

import org.junit.AfterClass;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TestRule;
import org.junit.runner.Description;
import org.junit.runners.model.Statement;

// Keep this class on Vintage until the custom rule has a Jupiter equivalent.
public class Issue1167Test {
	private static final List<String> events = new ArrayList<>();

	@Rule
	public final TestRule resource = new ResourceRule();

	private static final class ResourceRule implements TestRule {
		@Override
		public Statement apply(Statement base, Description description) {
			return new Statement() {
				@Override
				public void evaluate() throws Throwable {
					events.add("open");
					try {
						base.evaluate();
					} finally {
						events.add("close");
					}
				}
			};
		}
	}

	@Test
	public void customRuleWrapsTest() {
		assertEquals(List.of("open"), events);
		events.add("test");
	}

	@AfterClass
	public static void checkResourceClosed() {
		assertEquals(List.of("open", "test", "close"), events);
	}
}
