/*
 * Copyright (c) 2026 Carsten Hammer and others.
 * SPDX-License-Identifier: EPL-2.0
 *******************************************************************************/
package cases;

import java.nio.file.NoSuchFileException;

import org.hamcrest.CustomMatcher;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.ExpectedException;

public class Issue1124Test {
	private static final class MissingIndex extends CustomMatcher<NoSuchFileException> {
		MissingIndex() {
			super("the missing file is index.csv");
		}

		@Override
		public boolean matches(Object actual) {
			return actual instanceof NoSuchFileException ex && "index.csv".equals(ex.getFile());
		}
	}

	@Rule
	@SuppressWarnings("deprecation") // Deliberate JUnit 4 migration input.
	public final ExpectedException thrown= ExpectedException.none();

	@Test
	public void matchesFileName() throws NoSuchFileException {
		thrown.expect(new MissingIndex());
		throw new NoSuchFileException("index.csv");
	}
}
